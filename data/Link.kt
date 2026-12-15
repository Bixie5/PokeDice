package pokedice.data

import pokedice.core.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.*

/**
 * Two-phone battle link over a hotspot. One phone is the host: it listens on [PORT], runs the whole
 * [BattleSession] (so dice and rules are decided in one place) and pushes each player's private view
 * to the guest. The guest connects to the host's IP, sends its team and then only its choices.
 * Wire format: one JSON object per line.
 *   guest -> host: hello {name, team:[roster json]}, lead {idx}, act {kind: attack|switch, n}
 *   host -> guest: view {v, outcome}, err {m}
 * The UI polls [state]; nothing here calls back into the page.
 */
class BattleLink(private val dex: Pokedex, private val dice: Dice = RandomDice()) {
    enum class Role { HOST, GUEST, SOLO }

    companion object {
        const val PORT = 8899

        /** IPv4 addresses of this phone that a friend on the same hotspot could connect to. */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { it.hostAddress!! } }
        }.getOrDefault(emptyList())
    }

    private val lock = Any()
    private var role: Role? = null
    private var server: ServerSocket? = null
    private var sock: Socket? = null
    private var out: PrintWriter? = null
    private var session: BattleSession? = null
    private var myName = ""
    private var peerName: String? = null
    private var hostTeam: () -> List<Map<String, Any?>> = { emptyList() }
    private var guestView: Map<String, Any?>? = null
    private var guestOutcome: List<Map<String, Any?>>? = null
    private var error: String? = null
    private var connected = false
    private var soloAuto = true
    private var gen = 0   // bumps on every start/close so old threads know to stop

    // ---------------------------------------------------------------- host

    /** Starts listening. [team] is read when the guest arrives, so the host can still tweak its team until then. */
    fun host(name: String, port: Int = PORT, team: () -> List<Map<String, Any?>>): Int = synchronized(lock) {
        close()
        role = Role.HOST; myName = name; hostTeam = team
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        server = ss
        val my = ++gen
        Thread({
            try {
                while (gen == my) {
                    val s = ss.accept()
                    synchronized(lock) {
                        if (gen != my || sock != null) { runCatching { s.close() }; return@synchronized }
                        sock = s; connected = true
                        out = PrintWriter(s.getOutputStream().bufferedWriter(), true)
                    }
                    if (synchronized(lock) { sock === s }) readLoop(s, my)
                }
            } catch (e: Exception) { /* closed */ }
        }, "battle-accept").apply { isDaemon = true }.start()
        ss.localPort
    }

    private fun hostHandle(msg: Map<String, Any?>) {
        when (msg["t"] as? String) {
            "hello" -> {
                try {
                    peerName = (msg["name"] as? String)?.take(24) ?: "Player 2"
                    val theirs = msg["team"].list().map { CaughtPokemon.fromJson(it.obj()) }
                    val mine = hostTeam().map { CaughtPokemon.fromJson(it) }
                    session = BattleSession(dex, dice).also { it.start(myName, mine, peerName!!, theirs) }
                } catch (e: Exception) {
                    sendGuest(mapOf("t" to "err", "m" to (e.message ?: "Could not start the battle.")))
                    error = "Could not start: ${e.message}"
                    return
                }
            }
            "lead" -> if (!guarded { session!!.chooseLead(1, msg["idx"].int()) }) return
            "form" -> if (!guarded { session!!.transform(1, msg["to"].int()) }) return
            "act" -> if (!guarded {
                val n = msg["n"].int()
                session!!.choose(1, if (msg["kind"] == "switch") BattleSession.Action.Switch(n) else BattleSession.Action.Attack(n))
            }) return
        }
        pushToGuest()
    }

    /** Runs a guest request; on a rule violation tells the guest why and returns false. */
    private fun guarded(f: () -> Unit): Boolean = try { f(); true } catch (e: Exception) { sendGuest(mapOf("t" to "err", "m" to (e.message ?: "Not allowed"))); false }

    private fun pushToGuest() {
        val s = session ?: return
        sendGuest(mapOf("t" to "view", "v" to s.view(1), "outcome" to if (s.phase == BattleSession.Phase.OVER) s.outcome(1) else null))
    }

    private fun sendGuest(m: Map<String, Any?>) { out?.println(Json.write(m)) }

    // ---------------------------------------------------------------- solo (wild encounter on one phone)

    /** The wild Pokemon is controlled by this phone: with [auto] it rolls a d6 for its move slot each turn,
     *  otherwise someone picks its move through [actWild]. */
    fun solo(name: String, mine: List<Map<String, Any?>>, wild: Map<String, Any?>, auto: Boolean) = solo(name, mine, "Wild", listOf(wild), auto)

    /** Same, against a whole NPC team (Gym Leader, Elite Four, Champion): it leads with the first Pokemon and sends out the next ones itself. */
    fun solo(name: String, mine: List<Map<String, Any?>>, foeName: String, foe: List<Map<String, Any?>>, auto: Boolean) = synchronized(lock) {
        close()
        val s = BattleSession(dex, dice)
        s.start(name, mine.map { CaughtPokemon.fromJson(it) }, foeName, foe.map { CaughtPokemon.fromJson(it) })
        s.chooseLead(1, 0)
        session = s; role = Role.SOLO; myName = name; peerName = foeName; soloAuto = auto; connected = true
    }

    fun actWild(kind: String, n: Int) = synchronized(lock) {
        check(role == Role.SOLO && !soloAuto) { "The wild Pokemon chooses by itself." }
        session!!.choose(1, if (kind == "switch") BattleSession.Action.Switch(n) else BattleSession.Action.Attack(n))
    }

    private fun autoWild() {
        val s = session ?: return
        if (s.phase == BattleSession.Phase.REPLACE && s.view(1)["mustReplace"] == true && s.view(1)["picked"] == false) {
            val next = s.fighters(1).indexOfFirst { !it.c.fainted }
            if (next >= 0) s.choose(1, BattleSession.Action.Switch(next))
        }
        if (soloAuto && s.phase == BattleSession.Phase.PICK && s.view(1)["picked"] == false) s.choose(1, BattleSession.Action.Attack(dice.roll(6)))
    }

    // ---------------------------------------------------------------- guest

    fun join(name: String, ip: String, port: Int = PORT, team: List<Map<String, Any?>>) {
        synchronized(lock) { close() }
        val s = Socket()
        s.connect(InetSocketAddress(ip.trim(), port), 4000)
        synchronized(lock) {
            role = Role.GUEST; myName = name; sock = s; connected = true
            out = PrintWriter(s.getOutputStream().bufferedWriter(), true)
        }
        val my = synchronized(lock) { ++gen }
        out!!.println(Json.write(mapOf("t" to "hello", "name" to name, "team" to team)))
        Thread({ readLoop(s, my) }, "battle-read").apply { isDaemon = true }.start()
    }

    // ---------------------------------------------------------------- shared

    private fun readLoop(s: Socket, my: Int) {
        try {
            val r = BufferedReader(InputStreamReader(s.getInputStream()))
            while (true) {
                val line = r.readLine() ?: break
                val msg = Json.parse(line).obj()
                synchronized(lock) {
                    if (gen != my) return
                    if (role == Role.HOST) hostHandle(msg) else guestHandle(msg)
                }
            }
        } catch (e: Exception) { /* fall through to disconnect */ }
        synchronized(lock) {
            if (gen == my) {
                connected = false; sock = null; out = null
                if (session?.phase != BattleSession.Phase.OVER && guestOver().not()) error = "Connection lost."
            }
        }
    }

    private fun guestOver() = guestView?.get("over") == true

    private fun guestHandle(msg: Map<String, Any?>) {
        when (msg["t"] as? String) {
            "view" -> { guestView = msg["v"].obj(); guestOutcome = (msg["outcome"] as? List<*>)?.map { it.obj() }; error = null }
            "err" -> error = msg["m"] as? String
        }
    }

    // ---------------------------------------------------------------- player actions (either role)

    fun lead(idx: Int) = synchronized(lock) {
        when (role) {
            Role.HOST -> { requireNotNull(session) { "Waiting for the other player." }.chooseLead(0, idx); pushToGuest() }
            Role.SOLO -> { requireNotNull(session).chooseLead(0, idx); autoWild() }
            Role.GUEST -> send(mapOf("t" to "lead", "idx" to idx))
            null -> error("Not in a battle.")
        }
    }

    fun act(kind: String, n: Int) = synchronized(lock) {
        when (role) {
            Role.HOST -> {
                val s = requireNotNull(session) { "Waiting for the other player." }
                s.choose(0, if (kind == "switch") BattleSession.Action.Switch(n) else BattleSession.Action.Attack(n)); pushToGuest()
            }
            Role.SOLO -> { requireNotNull(session).choose(0, if (kind == "switch") BattleSession.Action.Switch(n) else BattleSession.Action.Attack(n)); autoWild() }
            Role.GUEST -> send(mapOf("t" to "act", "kind" to kind, "n" to n))
            null -> error("Not in a battle.")
        }
    }

    /** Free form change for my active Pokemon (Mega Evolution etc.). */
    fun form(to: Int) = synchronized(lock) {
        when (role) {
            Role.HOST -> { requireNotNull(session) { "Waiting for the other player." }.transform(0, to); pushToGuest() }
            Role.SOLO -> requireNotNull(session).transform(0, to)
            Role.GUEST -> send(mapOf("t" to "form", "to" to to))
            null -> error("Not in a battle.")
        }
    }

    private fun send(m: Map<String, Any?>) {
        check(connected && out != null) { "Not connected." }
        out!!.println(Json.write(m))
    }

    fun state(): Map<String, Any?> = synchronized(lock) {
        val s = session
        mapOf(
            "role" to role?.name?.lowercase(), "connected" to connected, "peer" to peerName, "error" to error,
            "listening" to (server?.isClosed == false), "ips" to if (role == Role.HOST) localAddresses() else emptyList<String>(),
            "port" to PORT,
            "view" to if (role == Role.HOST || role == Role.SOLO) s?.view(0) else guestView,
            "outcome" to if (role == Role.HOST || role == Role.SOLO) (if (s?.phase == BattleSession.Phase.OVER) s.outcome(0) else null) else guestOutcome,
            "wild" to if (role == Role.SOLO && !soloAuto) s?.view(1) else null, "auto" to soloAuto,
        )
    }

    fun close() = synchronized(lock) {
        gen++
        runCatching { sock?.close() }; runCatching { server?.close() }
        sock = null; server = null; out = null; session = null; role = null; connected = false
        peerName = null; guestView = null; guestOutcome = null; error = null
    }
}
