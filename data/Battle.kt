package pokedice.data

import pokedice.core.*

/**
 * One two-player battle. Runs on the host phone only; the guest phone just sends its choices and shows
 * the views the host sends back. Flow: both pick a lead -> each turn both secretly pick an action ->
 * the turn resolves with [BattleEngine] -> fainted Pokemon are replaced -> repeat until a team is wiped.
 *
 * Rules I had to interpret (see Api/UI text):
 *  - Switching uses your turn: you attack with the nil move (attack 0), so the opponent's attack lands
 *    on the Pokemon that came in. If both switch, nothing is hit.
 *  - After a Pokemon faints its replacement comes in for free (no turn used).
 *  - EXP is split by contribution: every Pokemon that dealt clash damage to an enemy shares that enemy's
 *    EXP in proportion to the damage it dealt (overkill doesn't count). Each share is worked out with
 *    BattleMath.expGain using the receiver's own level. Contributors that fainted still get their share.
 *    If an enemy fainted without any clash damage (e.g. poison), the opposing active Pokemon gets it all.
 *    Perks are 1.0 for now.
 */
class BattleSession(private val dex: Pokedex, private val dice: Dice = RandomDice()) {

    enum class Phase { LEADS, PICK, REPLACE, OVER }
    sealed class Action {
        data class Attack(val slot: Int) : Action()
        data class Switch(val index: Int) : Action()
    }

    class Fighter(val mon: CaughtPokemon, val c: Combatant) {
        var expGained = 0
        /** Form it is wearing in this battle (0 = none). Starts as whatever it came in with. */
        var formId = mon.form
        val uid get() = mon.uid
    }

    class Side(val name: String, val team: List<Fighter>) {
        var active = -1
        var action: Action? = null
        val current: Fighter? get() = team.getOrNull(active)
        val alive: List<Int> get() = team.indices.filter { !team[it].c.fainted }
        val allDown: Boolean get() = alive.isEmpty()
    }

    var phase = Phase.LEADS; private set
    var turn = 0; private set
    var winner: Int? = null; private set          // 0 or 1; null = none yet (or a draw when phase == OVER)
    var lastTurn: List<String> = emptyList(); private set
    private var lastDetail: Map<String, Any?>? = null
    private val sides = arrayOfNulls<Side>(2)
    /** Each player gets one form change (Mega Evolution etc.) per battle. */
    private val formUsed = BooleanArray(2)
    private val notes = mutableListOf<String>()
    private val leads = arrayOfNulls<Int>(2)
    /** victim -> (attacker -> damage dealt to that victim), used to split EXP. */
    private val dealt = HashMap<Fighter, MutableMap<Fighter, Int>>()

    fun start(nameA: String, teamA: List<CaughtPokemon>, nameB: String, teamB: List<CaughtPokemon>) {
        require(teamA.isNotEmpty() && teamB.isNotEmpty()) { "Both players need at least one Pokemon." }
        sides[0] = Side(nameA, teamA.map { fighter(it) })
        sides[1] = Side(nameB, teamB.map { fighter(it) })
        check(sides.all { it!!.alive.isNotEmpty() }) { "Each player needs a Pokemon that isn't fainted." }
        phase = Phase.LEADS
    }

    private fun fighter(p: CaughtPokemon) = Fighter(p, p.toCombatant(dex))
    private fun side(i: Int) = sides[i] ?: error("Battle hasn't started.")
    fun uids(i: Int): List<String> = side(i).team.map { it.uid }
    fun fighters(i: Int): List<Fighter> = side(i).team

    // ---------------------------------------------------------------- choices

    /** Returns true if this choice completed the round and the turn/phase advanced. */
    fun chooseLead(i: Int, index: Int): Boolean {
        check(phase == Phase.LEADS) { "Leads are already chosen." }
        val s = side(i)
        require(index in s.team.indices && !s.team[index].c.fainted) { "Pick a Pokemon that can battle." }
        leads[i] = index
        if (leads.any { it == null }) return false
        for (k in 0..1) side(k).active = leads[k]!!
        phase = Phase.PICK; turn = 1
        lastTurn = listOf("${side(0).name} sent out ${side(0).current!!.c.name}!", "${side(1).name} sent out ${side(1).current!!.c.name}!")
        return true
    }

    fun choose(i: Int, action: Action): Boolean {
        val s = side(i)
        when (phase) {
            Phase.PICK -> {
                check(s.action == null) { "You already chose this turn." }
                validate(s, action, allowStay = true)
            }
            Phase.REPLACE -> {
                check(s.current!!.c.fainted) { "Only a side with a fainted Pokemon picks a replacement." }
                check(s.action == null) { "You already chose a replacement." }
                check(action is Action.Switch) { "Pick a Pokemon to send out." }
                validate(s, action, allowStay = false)
            }
            else -> error("Nothing to choose right now.")
        }
        s.action = action
        return if (phase == Phase.PICK) { if (sides.all { it!!.action != null }) { resolve(); true } else false }
        else { if (sides.all { it!!.current!!.c.fainted.not() || it.action != null }) { replace(); true } else false }
    }

    /**
     * Free action (doesn't use the turn): player [i]'s active Pokemon takes form [formId] (Mega Evolution, Primal,
     * Gigantamax...). Max HP and current HP both go up by 100. Once per player per battle, before locking in a move.
     */
    fun transform(i: Int, formId: Int) {
        check(phase == Phase.PICK) { "Form changes happen while you're picking your move." }
        val s = side(i)
        check(s.action == null) { "Change form before you lock in your move." }
        check(!formUsed[i]) { "You already used your form change this battle." }
        val f = s.current ?: error("No Pokemon is out.")
        check(!f.c.fainted) { "That Pokemon has fainted." }
        check(f.formId == 0) { "${f.c.name} is already in a special form." }
        val sp = dex.species(formId) ?: error("Unknown form.")
        check(sp.isForm && sp.speciesId == f.mon.speciesId) { "That isn't a form of ${f.c.name}." }
        val from = f.c.name
        f.c.transform(f.mon.nickname ?: sp.displayName, sp.types, BattleMath.FORM_HP_BONUS)
        f.formId = formId; formUsed[i] = true
        val note = "${s.name}'s $from became ${sp.displayName}! (+${BattleMath.FORM_HP_BONUS} HP)"
        notes += note
        lastTurn = lastTurn + note
    }

    private fun validate(s: Side, a: Action, allowStay: Boolean) {
        when (a) {
            is Action.Attack -> require(a.slot in 1..CaughtPokemon.SLOT_COUNT) { "Slot must be 1-6." }
            is Action.Switch -> {
                require(a.index in s.team.indices) { "No such team member." }
                require(!s.team[a.index].c.fainted) { "That Pokemon has fainted." }
                require(a.index != s.active) { "That Pokemon is already out." }
            }
        }
    }

    // ---------------------------------------------------------------- turn

    private fun resolve() {
        val log = mutableListOf<String>()
        log += notes; notes.clear()
        val a = side(0); val b = side(1)
        val choice = IntArray(2)

        // switches happen first
        for (k in 0..1) {
            val s = side(k); val act = s.action
            if (act is Action.Switch) {
                val old = s.current!!
                old.c.onSwitchOut()
                s.active = act.index
                log += "${s.name} withdrew ${old.c.name} and sent out ${s.current!!.c.name}!"
            }
        }
        val fa = a.current!!; val fb = b.current!!
        val ca = (a.action as? Action.Attack)?.let { fa.mon.choiceFor(it.slot, dex) } ?: Choice(1, NIL_MOVE)
        val cb = (b.action as? Action.Attack)?.let { fb.mon.choiceFor(it.slot, dex) } ?: Choice(1, NIL_MOVE)
        var detail: Map<String, Any?>? = null
        if (a.action is Action.Attack || b.action is Action.Attack) {
            val hpA = fa.c.hp; val hpB = fb.c.hp
            val r = BattleEngine.resolveTurn(fa.c, ca, fb.c, cb, dice)
            log += r.log
            credit(fa, fb, minOf(r.damageToB, hpB))
            credit(fb, fa, minOf(r.damageToA, hpA))
            detail = mapOf(
                "atk" to listOf(r.attackA, r.attackB), "dmg" to listOf(r.damageToA, r.damageToB),
                "move" to listOf(if (a.action is Action.Attack) ca.move.name else "Switch", if (b.action is Action.Attack) cb.move.name else "Switch"),
                "slot" to listOf((a.action as? Action.Attack)?.slot, (b.action as? Action.Attack)?.slot),
            )
        } else log += "Both sides switched; nobody attacked."
        lastTurn = log; lastDetail = detail
        a.action = null; b.action = null

        // faint rewards: split each fainted Pokemon's EXP among everyone who damaged it
        if (fa.c.fainted) award(fa, fb, log)
        if (fb.c.fainted) award(fb, fa, log)

        finishRound(log)
    }

    private fun credit(attacker: Fighter, victim: Fighter, dmg: Int) {
        if (dmg > 0) dealt.getOrPut(victim) { mutableMapOf() }.merge(attacker, dmg, Int::plus)
    }

    /** [victim] fainted: hand out its EXP. [fallback] is the opposing active Pokemon. */
    private fun award(victim: Fighter, fallback: Fighter, log: MutableList<String>) {
        val shares = dealt.remove(victim).orEmpty()
        val total = shares.values.sum()
        if (total <= 0) {
            if (fallback.c.fainted) return
            val xp = BattleMath.expGain(fallback.c.level, victim.c.level)
            fallback.expGained += xp
            log += "${fallback.c.name} earned $xp EXP!"
            return
        }
        for ((who, dmg) in shares) {
            val pct = dmg.toDouble() / total
            val xp = Math.round(BattleMath.expGain(who.c.level, victim.c.level) * pct).toInt().coerceAtLeast(1)
            who.expGained += xp
            log += "${who.c.name} earned $xp EXP (${Math.round(pct * 100)}% of the damage)."
        }
    }

    private fun replace() {
        val log = mutableListOf<String>()
        for (k in 0..1) {
            val s = side(k); val act = s.action
            if (act is Action.Switch) {
                s.active = act.index
                log += "${s.name} sent out ${s.current!!.c.name}!"
            }
            s.action = null
        }
        lastTurn = log; lastDetail = null
        phase = Phase.PICK
        turn++
    }

    private fun finishRound(log: MutableList<String>) {
        val s0 = side(0); val s1 = side(1)
        val out0 = s0.allDown; val out1 = s1.allDown
        if (out0 || out1) {
            phase = Phase.OVER
            winner = when { out0 && out1 -> null; out0 -> 1; else -> 0 }
            log += if (winner == null) "Both teams are out. It's a draw!" else "${side(winner!!).name} wins the battle!"
            lastTurn = log
            return
        }
        if (s0.current!!.c.fainted || s1.current!!.c.fainted) { phase = Phase.REPLACE; return }
        turn++
    }

    // ---------------------------------------------------------------- views

    /** Everything player [i] is allowed to see, as plain JSON-able maps. */
    fun view(i: Int): Map<String, Any?> {
        val me = side(i); val foe = side(1 - i)
        val foeTypes = if (phase == Phase.LEADS) null else foe.current?.c?.types
        fun slots(f: Fighter) = (1..CaughtPokemon.SLOT_COUNT).map { n ->
            val m = dex.move(f.mon.slotMoveId(n))
            mapOf("slot" to n, "value" to BattleMath.slotValue(n),
                "move" to m?.let { mm -> mapOf("id" to mm.id, "n" to mm.displayName, "t" to mm.type.name.lowercase(), "c" to mm.category.name.lowercase(), "pw" to mm.power, "ac" to mm.accuracy,
                    "mult" to if (foeTypes != null && mm.category != Category.STATUS) TypeChart.against(mm.type, foeTypes) else null) })
        }
        fun pub(f: Fighter) = mapOf(
            "uid" to f.uid, "id" to (if (f.formId != 0) f.formId else f.mon.speciesId), "form" to f.formId, "n" to f.c.name, "lv" to f.c.level, "hp" to f.c.hp, "maxHp" to f.c.maxHp,
            "t" to f.c.types.map { it.name.lowercase() }, "status" to f.c.status?.label, "confused" to (f.c.confusedTurns > 0),
            "atk" to f.c.stage(Stat.ATK), "def" to f.c.stage(Stat.DEF), "spd" to f.c.stage(Stat.SPD), "fainted" to f.c.fainted,
        )
        val mustReplace = phase == Phase.REPLACE && me.current?.c?.fainted == true
        return mapOf(
            "phase" to phase.name.lowercase(), "turn" to turn, "you" to me.name, "foeName" to foe.name,
            "team" to me.team.mapIndexed { idx, f -> pub(f) + mapOf("idx" to idx, "slots" to slots(f), "expGained" to f.expGained) },
            "active" to me.active, "picked" to (me.action != null || (phase == Phase.LEADS && leads[i] != null)),
            "foePicked" to (foe.action != null || (phase == Phase.LEADS && leads[1 - i] != null)),
            "foeActive" to foe.current?.takeIf { phase != Phase.LEADS }?.let { pub(it) },
            "foeLeft" to foe.alive.size, "foeTeam" to foe.team.size,
            "mustReplace" to mustReplace, "waitingReplace" to (phase == Phase.REPLACE && !mustReplace),
            "log" to lastTurn, "detail" to lastDetail?.let { d ->
                // from this player's point of view: [0] = me, [1] = foe
                val flip = i == 1
                d.mapValues { (_, v) -> if (flip) (v as List<*>).reversed() else v }
            },
            "over" to (phase == Phase.OVER),
            "result" to if (phase == Phase.OVER) (if (winner == null) "draw" else if (winner == i) "win" else "loss") else null,
            "money" to if (phase == Phase.OVER) money(i) else null,
            "formUsed" to formUsed[i],
        )
    }

    /** Signed Poke Dollars for player [i] at the end: the loser pays the loss penalty and the winner gets exactly that. */
    fun money(i: Int): Long {
        val w = winner ?: return 0L
        val loser = side(1 - w)
        val pay = Economy.penalty(loser.team.maxOf { it.c.level }, loser.team.size)
        return if (w == i) pay else -pay
    }

    /** What to write back to player [i]'s roster when the battle ends: final HP and EXP earned. */
    fun outcome(i: Int): List<Map<String, Any?>> = side(i).team.map {
        mapOf("uid" to it.uid, "hp" to it.c.hp, "exp" to it.expGained)
    }
}
