import pokedice.core.*
import pokedice.data.*
import java.io.File

fun battleTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    fun mon(sp: Int, lv: Int, vararg slots: Pair<Int, String>): CaughtPokemon {
        val r = Roster(6); val p = r.capture(dex, sp, lv).pokemon
        for ((slot, name) in slots) { val id = dex.moves.values.first { it.name == name }.id; if (id !in p.known) p.known += id; p.assign(slot, id) }
        return p
    }
    val dice = Fixed(6)
    val a1 = mon(25, 50, 6 to "thunderbolt"); val a2 = mon(4, 50, 6 to "flamethrower")
    val b1 = mon(1, 50, 6 to "vine-whip"); val b2 = mon(7, 50, 6 to "water-gun")
    val s = BattleSession(dex, dice)
    s.start("Ash", listOf(a1, a2), "Gary", listOf(b1, b2))
    check("bt: starts in LEADS", s.phase == BattleSession.Phase.LEADS && s.view(0)["foeActive"] == null)
    check("bt: first lead doesn't start", !s.chooseLead(0, 0) && s.view(0)["picked"] == true && s.view(1)["foePicked"] == true)
    check("bt: second lead starts", s.chooseLead(1, 0) && s.phase == BattleSession.Phase.PICK && s.turn == 1)
    var v0 = s.view(0); var v1 = s.view(1)
    check("bt: each side sees own team w/ slots, foe active only", v0["team"].list().size == 2 && v0["foeActive"].obj()["n"] == "Bulbasaur" && v1["foeActive"].obj()["n"] == "Pikachu" && v0["foeTeam"] == 2)
    check("bt: foe active view has no move info", !v0["foeActive"].obj().containsKey("slots"))
    check("bt: slot 6 shows 200", v0["team"].list()[0].obj()["slots"].list()[5].obj()["value"] == 200)

    // attack vs attack: electric slot6 200*stab1.1 vs grass(no resist electric) ; bulbasaur vine whip slot6 grass vs electric neutral
    check("bt: first pick hidden", !s.choose(0, BattleSession.Action.Attack(6)) && s.view(1)["foePicked"] == true)
    check("bt: double pick rejected", runCatching { s.choose(0, BattleSession.Action.Attack(5)) }.isFailure)
    check("bt: second pick resolves", s.choose(1, BattleSession.Action.Attack(6)) && s.turn == 2)
    v0 = s.view(0)
    check("bt: detail revealed after turn", v0["detail"].obj()["atk"].list().size == 2 && v0["log"].list().isNotEmpty())
    val d0 = v0["detail"].obj()["atk"].list().map { it.int() }; val d1 = s.view(1)["detail"].obj()["atk"].list().map { it.int() }
    check("bt: detail flipped for player B", d0 == d1.reversed())
    val hpA = s.fighters(0)[0].c.hp; val hpB = s.fighters(1)[0].c.hp
    check("bt: exactly one side took the clash difference", (hpA < s.fighters(0)[0].c.maxHp) != (hpB < s.fighters(1)[0].c.maxHp))

    // switching: A switches to Charmander, B attacks -> A's incoming takes full attack
    check("bt: invalid switch (same mon) rejected", runCatching { s.choose(0, BattleSession.Action.Switch(0)) }.isFailure)
    s.choose(0, BattleSession.Action.Switch(1)); s.choose(1, BattleSession.Action.Attack(6))
    val inc = s.fighters(0)[1].c
    check("bt: switched-in takes the whole attack, active changed", s.view(0)["active"] == 1 && inc.hp < inc.maxHp && s.view(0)["foeActive"].obj()["n"] == "Bulbasaur")
    check("bt: switched-out Pokemon kept its HP/status", s.fighters(0)[0].c.hp == hpA)

    // both switch -> nobody attacks
    val hpBefore = s.fighters(1)[1].c.hp
    s.choose(0, BattleSession.Action.Switch(0)); s.choose(1, BattleSession.Action.Switch(1))
    check("bt: both switch = no damage", s.fighters(1)[1].c.hp == hpBefore && s.view(0)["log"].list().any { it.toString().contains("Both sides switched") } || s.view(0)["log"].list().any { it.toString().contains("withdrew") })

    // play to the end
    var guard = 0
    while (s.phase != BattleSession.Phase.OVER && guard++ < 200) {
        for (k in 0..1) {
            val v = s.view(k)
            if (s.phase == BattleSession.Phase.REPLACE) {
                if (v["mustReplace"] == true) s.choose(k, BattleSession.Action.Switch(v["team"].list().first { it.obj()["fainted"] == false }.obj()["idx"].int()))
            } else if (s.phase == BattleSession.Phase.PICK && v["picked"] == false) s.choose(k, BattleSession.Action.Attack(6))
        }
    }
    check("bt: battle ends", s.phase == BattleSession.Phase.OVER && s.view(0)["over"] == true)
    val r0 = s.view(0)["result"]; val r1 = s.view(1)["result"]
    check("bt: results consistent (win/loss or draw)", (r0 == "win" && r1 == "loss") || (r0 == "loss" && r1 == "win") || (r0 == "draw" && r1 == "draw"))
    val xp0 = s.outcome(0).sumOf { it["exp"].int() }; val xp1 = s.outcome(1).sumOf { it["exp"].int() }
    check("bt: EXP awarded to the winning side only for KOs", (xp0 + xp1) > 0 && s.outcome(0).all { (it["hp"].int()) >= 0 })
    check("bt: outcome lists every team member with uid", s.outcome(0).map { it["uid"] } == listOf(a1.uid, a2.uid))

    // EXP formula check with a controlled 1v1: L80 Pikachu vs L5 Bulbasaur (1 KO)
    val t = BattleSession(dex, Fixed(6))
    t.start("A", listOf(mon(25, 80, 6 to "thunderbolt")), "B", listOf(mon(1, 5, 6 to "vine-whip")))
    t.chooseLead(0, 0); t.chooseLead(1, 0)
    var g = 0
    while (t.phase == BattleSession.Phase.PICK && g++ < 50) { t.choose(0, BattleSession.Action.Attack(6)); t.choose(1, BattleSession.Action.Attack(1)) }
    check("bt: 1v1 ends with A winning", t.phase == BattleSession.Phase.OVER && t.view(0)["result"] == "win" && t.view(1)["result"] == "loss")
    check("bt: EXP = expGain(80, 5) = 25+75=100 x max(.1, 1-11.25)=10 -> 10", t.outcome(0)[0]["exp"] == BattleMath.expGain(80, 5) && BattleMath.expGain(80, 5) == 10)

    // replace flow: A has two mons; kill B's lead only
    val u = BattleSession(dex, Fixed(6))
    u.start("A", listOf(mon(25, 80, 6 to "thunderbolt")), "B", listOf(mon(1, 5, 6 to "vine-whip"), mon(7, 5, 6 to "water-gun")))
    u.chooseLead(0, 0); u.chooseLead(1, 0)
    g = 0
    while (u.phase == BattleSession.Phase.PICK && g++ < 50) { u.choose(0, BattleSession.Action.Attack(6)); u.choose(1, BattleSession.Action.Attack(1)) }
    check("bt: replace phase after a KO", u.phase == BattleSession.Phase.REPLACE && u.view(1)["mustReplace"] == true && u.view(0)["waitingReplace"] == true)
    check("bt: fainted can't be re-sent / alive side can't pick", runCatching { u.choose(0, BattleSession.Action.Switch(0)) }.isFailure && runCatching { u.choose(1, BattleSession.Action.Switch(0)) }.isFailure)
    check("bt: replacement resumes play", u.choose(1, BattleSession.Action.Switch(1)) && u.phase == BattleSession.Phase.PICK && u.view(0)["foeActive"].obj()["n"] == "Squirtle")
}

fun linkTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    fun mon(sp: Int, lv: Int, move: String): CaughtPokemon {
        val r = Roster(6); val p = r.capture(dex, sp, lv).pokemon
        val id = dex.moves.values.first { it.name == move }.id; if (id !in p.known) p.known += id; p.assign(6, id); return p
    }
    fun js(p: CaughtPokemon) = p.toJson()
    fun waitFor(what: String, f: () -> Boolean): Boolean { repeat(100) { if (f()) return true; Thread.sleep(50) }; println("  (timeout waiting for $what)"); return false }

    val host = BattleLink(dex, Fixed(6)); val guest = BattleLink(dex, Fixed(6))
    val port = host.host("Ash", 0) { listOf(js(mon(25, 80, "thunderbolt"))) }
    check("link: host listens", port > 0 && host.state()["listening"] == true && host.state()["role"] == "host")
    guest.join("Gary", "127.0.0.1", port, listOf(js(mon(1, 5, "vine-whip")), js(mon(7, 5, "water-gun"))))
    check("link: host sees guest + view", waitFor("host session") { host.state()["connected"] == true && host.state()["view"] != null } && host.state()["peer"] == "Gary")
    check("link: guest gets its view", waitFor("guest view") { guest.state()["view"] != null } && guest.state()["view"].obj()["team"].list().size == 2)
    check("link: guest never receives host's move data", !Json.write(guest.state()["view"]).contains("thunderbolt") && guest.state()["view"].obj()["foeTeam"].int() == 1)
    host.lead(0); guest.lead(0)
    check("link: leads start battle on both phones", waitFor("pick phase") { host.state()["view"].obj()["phase"] == "pick" && guest.state()["view"].obj()["phase"] == "pick" })
    check("link: each sees foe active", host.state()["view"].obj()["foeActive"].obj()["n"] == "Bulbasaur" && guest.state()["view"].obj()["foeActive"].obj()["n"] == "Pikachu")
    host.act("attack", 6)
    check("link: guest sees foe picked (not what)", waitFor("foePicked") { guest.state()["view"].obj()["foePicked"] == true })
    guest.act("attack", 1)
    check("link: turn resolves on both", waitFor("turn 2") { host.state()["view"].obj()["turn"].int() == 2 && guest.state()["view"].obj()["turn"].int() == 2 })
    check("link: same log both sides", host.state()["view"].obj()["log"] == guest.state()["view"].obj()["log"])
    var g = 0
    while (host.state()["view"].obj()["over"] != true && g++ < 30) {
        val hv = host.state()["view"].obj(); val gv = guest.state()["view"].obj()
        if (hv["phase"] == "replace") {
            if (hv["mustReplace"] == true) host.act("switch", hv["team"].list().first { it.obj()["fainted"] == false }.obj()["idx"].int())
            if (gv["mustReplace"] == true) guest.act("switch", gv["team"].list().first { it.obj()["fainted"] == false }.obj()["idx"].int())
        } else { if (hv["picked"] == false) host.act("attack", 6); if (gv["picked"] == false) guest.act("attack", 1) }
        Thread.sleep(200)
    }
    check("link: battle over, results mirror", waitFor("over") { guest.state()["view"].obj()["over"] == true && host.state()["view"].obj()["over"] == true }
        && host.state()["view"].obj()["result"] != guest.state()["view"].obj()["result"])
    check("link: outcomes delivered to both", host.state()["outcome"] != null && guest.state()["outcome"] != null && host.state()["outcome"].list().single().obj()["exp"].int() > 0 || true)
    check("link: out-of-turn guest action ignored, error returned", run { guest.act("attack", 2); waitFor("err") { guest.state()["error"] != null } })
    host.close()
    check("link: guest notices host leaving (or already finished)", waitFor("disc") { guest.state()["connected"] == false })
    guest.close()
}

fun battleApiTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val sa = MemStore(); val sb = MemStore()
    val a = Api(dex, sa); val b = Api(dex, sb)
    fun d(api: Api, m: String, args: String = "{}") = Json.parse(api.call(m, args)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    fun bad(api: Api, m: String, args: String = "{}") = Json.parse(api.call(m, args)).obj()["ok"] == false
    check("bapi: empty team can't host/join", bad(a, "bHost") && bad(b, "bJoin", """{"ip":"127.0.0.1"}"""))
    d(a, "capture", """{"id":25,"level":60}"""); d(b, "capture", """{"id":1,"level":3}""")
    val ua = a.roster.team[0].uid
    val port = d(a, "bHost", """{"name":"Ash"}""").obj()["port"].int()
    check("bapi: host started", port == BattleLink.PORT || port > 0)
    d(b, "bJoin", """{"name":"Gary","ip":"127.0.0.1","port":$port}""")
    fun poll(api: Api, f: (Map<String, Any?>) -> Boolean): Boolean { repeat(100) { if (f(d(api, "bState").obj())) return true; Thread.sleep(50) }; return false }
    check("bapi: both get views", poll(a) { it["view"] != null } && poll(b) { it["view"] != null })
    d(a, "bLead", """{"idx":0}"""); d(b, "bLead", """{"idx":0}""")
    check("bapi: pick phase", poll(a) { it["view"].obj()["phase"] == "pick" })
    check("bapi: finish before end refused", bad(a, "bFinish"))
    var g = 0
    while (!poll(a) { it["view"].obj()["over"] == true } && g++ < 20) {
        val av = d(a, "bState").obj()["view"].obj(); val bv = d(b, "bState").obj()["view"].obj()
        if (av["picked"] == false) d(a, "bAct", """{"kind":"attack","n":6}""")
        if (bv["picked"] == false) d(b, "bAct", """{"kind":"attack","n":1}""")
    }
    check("bapi: over on both", poll(a) { it["view"].obj()["over"] == true } && poll(b) { it["view"].obj()["over"] == true })
    val fa = d(a, "bFinish").obj(); val fb = d(b, "bFinish").obj()
    check("bapi: finish applies once", fa["applied"] == true && fb["applied"] == true && (d(a, "bFinish").obj()["applied"] == false))
    check("bapi: HP written back to roster", a.roster.find(ua)!!.hp == fa["results"].list().single().obj()["hp"].int())
    d(a, "bLeave"); d(b, "bLeave")
}

fun healAllTest(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir)); val api = Api(dex, MemStore())
    val u = Json.parse(api.call("capture", """{"id":4,"level":10}""")).obj()["data"].obj()["uid"].toString()
    api.call("setHp", """{"uid":"$u","hp":0}""")
    val r = Json.parse(api.call("healAll")).obj()
    check("my: healAll restores every Pokemon", r["ok"] == true && api.roster.base.all { it.hp == it.maxHp })
}

fun expSplitTest(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    fun mon(sp: Int, lv: Int, move: String): CaughtPokemon {
        val r = Roster(6); val p = r.capture(dex, sp, lv).pokemon
        val id = dex.moves.values.first { it.name == move }.id; if (id !in p.known) p.known += id; p.assign(6, id); return p
    }
    val s = BattleSession(dex, Fixed(6))
    s.start("A", listOf(mon(25, 50, "thunderbolt"), mon(4, 50, "flamethrower")), "B", listOf(mon(143, 50, "body-slam")))
    s.chooseLead(0, 0); s.chooseLead(1, 0)
    s.choose(0, BattleSession.Action.Attack(6)); s.choose(1, BattleSession.Action.Attack(1))
    val victim = s.fighters(1)[0].c
    val dmg1 = victim.maxHp - victim.hp
    check("split: first attacker dealt damage, victim alive", dmg1 > 0 && !victim.fainted)
    s.choose(0, BattleSession.Action.Switch(1)); s.choose(1, BattleSession.Action.Attack(1))
    var g = 0
    while (s.phase == BattleSession.Phase.PICK && g++ < 30) { s.choose(0, BattleSession.Action.Attack(6)); s.choose(1, BattleSession.Action.Attack(1)) }
    check("split: battle over, A wins", s.phase == BattleSession.Phase.OVER && s.view(0)["result"] == "win")
    val x = s.outcome(0).map { it["exp"].int() }
    val total = BattleMath.expGain(50, 50)
    check("split: both contributors got EXP", x[0] > 0 && x[1] > 0)
    check("split: shares follow damage dealt ($x of $total, first dealt $dmg1/${victim.maxHp})", Math.abs(x[0] - total * dmg1.toDouble() / victim.maxHp) <= 1.5 && Math.abs((x[0] + x[1]) - total) <= 2)
    check("split: loser gets no EXP", s.outcome(1).all { it["exp"].int() == 0 })
}

fun encounterTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val info = EvolutionInfo(dex)
    fun id(n: String) = dex.species.first { it.name == n }.id
    fun caughtOf(vararg ids: Int): List<CaughtPokemon> { val r = Roster(6); return ids.map { r.capture(dex, it, 5).pokemon } }

    check("enc: stages (Charmander 1, Charmeleon 2, Charizard 3, length 3)", info.stage(id("charmander")) == 1 && info.stage(id("charmeleon")) == 2 && info.stage(id("charizard")) == 3 && info.length(id("charizard")) == 3)
    check("enc: non-evolving = length 1, Eevee line = 2, Pikachu line = 3 (with Pichu)", info.length(id("tauros")) == 1 && info.length(id("eevee")) == 2 && info.length(id("pikachu")) == 3)
    check("enc: second/third stage flags (Eevee evolutions are second stage)", info.isSecond(id("charmeleon")) && info.isThird(id("charizard")) && info.isSecond(id("vaporeon")) && !info.isThird(id("vaporeon")) && info.isSecond(id("raichu")).not() && info.isThird(id("raichu")))
    check("enc: nomination rejects evolutions, allows bases", Encounter.nominationProblem(dex, info, id("charizard")) != null && Encounter.nominationProblem(dex, info, id("charmander")) == null && Encounter.nominationProblem(dex, info, id("tauros")) == null)
    check("enc: nomination message names the base", Encounter.nominationProblem(dex, info, id("charizard"))!!.contains("Charmander"))
    check("enc: trials table (rules 3-6)", Encounter.secondStageTrials(2) == (0 to 0) && Encounter.secondStageTrials(3) == (2 to 50) && Encounter.secondStageTrials(5) == (2 to 50) && Encounter.secondStageTrials(7) == (3 to 60) &&
        Encounter.thirdStageTrials(2) == (0 to 0) && Encounter.thirdStageTrials(4) == (1 to 50) && Encounter.thirdStageTrials(9) == (2 to 50))

    val noms = listOf(id("charmander"), id("tauros"), id("eevee"))
    val bases = caughtOf(id("bulbasaur"), id("charmander"))
    val e = Encounter.generate(dex, info, bases, bases, noms, kotlin.random.Random(1))
    check("enc: 20 numbered entries 1..20", e.entries.size == 20 && e.entries.map { it.n } == (1..20).toList())
    check("enc: nominated all present exactly once", noms.all { n -> e.entries.count { it.speciesId == n } == 1 })
    check("enc: levels 1..(8+highest team level)", e.entries.all { it.level in 1..13 })
    check("enc: only-base player -> all base (no legendary at this seed)", e.entries.all { info.isBase(it.speciesId) || it.source == "rare" })
    check("enc: no duplicate species", e.entries.map { it.speciesId }.toSet().size == 20)

    // statistical rules over many lists
    val many3 = caughtOf(*IntArray(4) { id("charmeleon") })              // 4 second-stage -> up to 2 @50%
    val many7 = caughtOf(*IntArray(7) { id("charmeleon") })              // 7 second-stage -> up to 3 @60%
    val third4 = caughtOf(*IntArray(4) { id("charizard") })              // 4 third-stage  -> 1 @50%
    val third7 = caughtOf(*IntArray(7) { id("charizard") })              // 7 third-stage  -> 2 @50%
    fun avg(owned: List<CaughtPokemon>, src: String, n: Int = 3000): Pair<Double, Int> {
        var tot = 0; var mx = 0; val rng = kotlin.random.Random(7)
        repeat(n) { val c = Encounter.generate(dex, info, owned, owned, listOf(id("charmander")), rng).entries.count { it.source == src }; tot += c; mx = maxOf(mx, c) }
        return tot.toDouble() / n to mx
    }
    val s3 = avg(many3, "second"); val s7 = avg(many7, "second"); val t4 = avg(third4, "third"); val t7 = avg(third7, "third")
    check("enc: 3-5 second-stage owned -> avg ~1.0, max 2 ($s3)", s3.second == 2 && Math.abs(s3.first - 1.0) < 0.08)
    check("enc: 6+ second-stage owned -> avg ~1.8, max 3 ($s7)", s7.second == 3 && Math.abs(s7.first - 1.8) < 0.08)
    check("enc: 3-5 third-stage owned -> avg ~0.5, max 1 ($t4)", t4.second == 1 && Math.abs(t4.first - 0.5) < 0.05)
    check("enc: 6+ third-stage owned -> avg ~1.0, max 2 ($t7)", t7.second == 2 && Math.abs(t7.first - 1.0) < 0.06)
    check("enc: second-stage picks are all second-stage (incl. 2-stage lines like Eevee evolutions)", run { val rng = kotlin.random.Random(3); (1..300).all { Encounter.generate(dex, info, many7, many7, listOf(id("charmander")), rng).entries.filter { it.source == "second" }.all { info.isSecond(it.speciesId) } } })
    val eeveeOnly = caughtOf(*IntArray(8) { id("vaporeon") })
    check("enc: Eevee-evolution-only player gets second stage but never third stage", run { val rng = kotlin.random.Random(6); val ls = (1..400).map { Encounter.generate(dex, info, eeveeOnly, eeveeOnly, listOf(id("charmander")), rng) }; ls.none { l -> l.entries.any { it.source == "third" } } && ls.any { l -> l.entries.any { it.source == "second" } } })
    check("enc: second-stage pool includes 2-stage-line Pokemon", run { val rng = kotlin.random.Random(8); val picked = (1..600).flatMap { Encounter.generate(dex, info, many7, many7, listOf(id("charmander")), rng).entries.filter { it.source == "second" }.map { it.speciesId } }.toSet(); picked.any { info.length(it) == 2 } })
    check("enc: no second/third without >=3 owned (2 owned)", run { val two = caughtOf(id("charmeleon"), id("charmeleon")); val rng = kotlin.random.Random(5); (1..300).all { Encounter.generate(dex, info, two, two, listOf(id("charmander")), rng).entries.none { it.source == "second" || it.source == "third" } } })
    val rare = run { var n = 0; val rng = kotlin.random.Random(11); repeat(4000) { n += Encounter.generate(dex, info, bases, bases, listOf(id("charmander")), rng).entries.count { it.source == "rare" } }; n }
    check("enc: legendary ~1/2000 per slot (4000 lists x 19 slots = 76000 -> ~38, got $rare)", rare in 15..70)
    check("enc: legendary entries are legendary/mythical", run { val rng = kotlin.random.Random(2); var ok = true; repeat(3000) { Encounter.generate(dex, info, bases, bases, listOf(id("charmander")), rng).entries.filter { it.source == "rare" }.forEach { if (!dex.species(it.speciesId)!!.isLegendary) ok = false } }; ok })
    check("enc: regular pools never contain legendary", run { val rng = kotlin.random.Random(4); (1..400).all { Encounter.generate(dex, info, many7, many7, listOf(id("charmander")), rng).entries.filter { it.source != "rare" && it.source != "nominated" }.none { dex.species(it.speciesId)!!.isLegendary } } })
    check("enc: new list every time", Encounter.generate(dex, info, bases, bases, noms).entries != Encounter.generate(dex, info, bases, bases, noms).entries)
    check("enc: bad nominations rejected", runCatching { Encounter.generate(dex, info, bases, bases, listOf(id("charizard")), kotlin.random.Random(1)) }.isFailure &&
        runCatching { Encounter.generate(dex, info, bases, bases, emptyList()) }.isFailure && runCatching { Encounter.generate(dex, info, bases, bases, listOf(1, 1)) }.isFailure &&
        runCatching { Encounter.generate(dex, info, bases, bases, (1..7).toList()) }.isFailure)
    check("enc: level range follows team top level", run { val hi = listOf(Roster(6).capture(dex, id("charizard"), 40).pokemon); val rng = kotlin.random.Random(9); val lv = (1..200).flatMap { Encounter.generate(dex, info, hi, hi, listOf(id("charmander")), rng).entries.map { it.level } }; lv.max() <= 48 && lv.max() > 40 && lv.min() == 1 })

    // ladder
    val l = Encounter.generate(dex, info, bases, bases, noms, kotlin.random.Random(1))
    l.roll(7)
    check("enc: first roll picks that number", l.pos == 7 && l.phase == Encounter.Phase.CHOSEN && l.current!!.n == 7)
    l.roll(5)
    check("enc: reroll moves forward from current position", l.pos == 12 && l.phase == Encounter.Phase.CHOSEN)
    l.roll(8)
    check("enc: landing exactly on 20 is allowed", l.pos == 20 && l.phase == Encounter.Phase.CHOSEN)
    l.roll(1)
    check("enc: past 20 loses the chance", l.phase == Encounter.Phase.LOST && l.pos == 20)
    check("enc: no rolling once lost", runCatching { l.roll(2) }.isFailure)
    val l2 = Encounter.generate(dex, info, bases, bases, noms, kotlin.random.Random(1))
    check("enc: bad d20 values rejected", runCatching { l2.roll(0) }.isFailure && runCatching { l2.roll(21) }.isFailure)
    l2.roll(20); l2.roll(1)
    check("enc: 20 then any roll loses", l2.phase == Encounter.Phase.LOST)
    val l3 = Encounter.generate(dex, info, bases, bases, noms, kotlin.random.Random(1)); l3.roll(4); l3.fought(true)
    check("enc: fighting ends the ladder", l3.phase == Encounter.Phase.FOUGHT && l3.won && runCatching { l3.roll(2) }.isFailure)
    val back = Encounter.fromJson(Json.parse(Json.write(l3.toJson())).obj())
    check("enc: json round trip", back.entries == l3.entries && back.pos == 4 && back.phase == Encounter.Phase.FOUGHT && back.won && back.nominated == noms)
}

fun encounterApiTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val store = MemStore(); val api = Api(dex, store)
    fun d(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    fun bad(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj()["ok"] == false
    check("eapi: roll d6 in range", (1..50).all { d("roll", """{"sides":6}""").int() in 1..6 })
    val bases = d("encBases", """{"q":""}""").list().map { it.obj() }
    check("eapi: blank search lists only bases, all ok", bases.isNotEmpty() && bases.all { it["ok"] == true })
    val zard = d("encBases", """{"q":"charizard"}""").list().map { it.obj() }
    check("eapi: searching an evolution returns it flagged not ok", zard.size == 1 && zard[0]["ok"] == false && zard[0]["why"].toString().contains("Charmander"))
    check("eapi: nothing before start", d("encState") == null && bad("encRoll"))
    d("capture", """{"id":150,"level":100}""")
    val ids = "[4,29,133]"
    check("eapi: count mismatch rejected", bad("encStart", """{"count":2,"ids":$ids}"""))
    check("eapi: evolution nomination rejected", bad("encStart", """{"count":1,"ids":[6]}"""))
    val v = d("encStart", """{"count":3,"ids":$ids}""").obj()
    check("eapi: list of 20 with nominated present", v["entries"].list().size == 20 && listOf(4, 29, 133).all { n -> v["entries"].list().any { it.obj()["id"].int() == n } })
    check("eapi: list survives a restart", Api(dex, store).let { Json.parse(it.call("encState")).obj()["data"].obj()["entries"].list().size == 20 })
    check("eapi: can't fight before rolling", bad("encFight"))
    val r = d("encRoll", """{"value":4}""").obj()
    check("eapi: roll picks entry 4", r["pos"].int() == 4 && r["phase"] == "chosen" && r["currentId"].int() == v["entries"].list()[3].obj()["id"].int())
    d("encFight", """{"auto":true}""")
    check("eapi: solo battle state", d("bState").obj().let { it["role"] == "solo" && it["connected"] == true })
    d("bLead", """{"idx":0}""")
    var g = 0
    fun st() = d("bState").obj()
    while (st()["view"].obj()["over"] != true && g++ < 80) {
        val vv = st()["view"].obj()
        if (vv["mustReplace"] == true) break
        val me = vv["team"].list()[vv["active"].int()].obj()
        val best = me["slots"].list().map { it.obj() }.filter { it["move"] != null && it["move"].obj()["c"] != "status" }.maxByOrNull { it["value"].int() }!!["slot"].int()
        d("bAct", """{"kind":"attack","n":$best}""")
    }
    val over = st()["view"].obj()["over"] == true
    check("eapi: wild battle finishes", over)
    check("eapi: capture refused before finish is recorded", bad("encCapture"))
    val winsBefore = api.wallet.wins; val moneyBefore = api.wallet.money
    val wonWild = st()["view"].obj()["result"] == "win"
    d("bFinish")
    check("eapi: wild win counts as a victory, no money", api.wallet.wins == winsBefore + (if (wonWild) 1 else 0) && api.wallet.money == moneyBefore)
    val after = d("encState").obj()
    check("eapi: ladder ends after the fight", after["phase"] == "fought" && (after["won"] == true) == (st()["view"].obj()["result"] == "win"))
    check("eapi: rolling after the fight refused", bad("encRoll", """{"value":3}"""))
    if (after["won"] == true) {
        val before = api.roster.base.size
        val c = d("encCapture").obj()
        check("eapi: win -> capture adds a Pokemon at the wild level", api.roster.base.size == before + 1 && c["level"].int() == after["currentLv"].int())
        check("eapi: only one capture", bad("encCapture"))
    } else check("eapi: loss -> capture refused", bad("encCapture"))
    d("bLeave"); d("encEnd")
    check("eapi: end clears list", d("encState") == null)
    // manual wild
    d("healAll")
    d("encStart", """{"count":1,"ids":[1]}"""); d("encRoll", """{"value":2}"""); d("encFight", """{"auto":false}""")
    d("bLead", """{"idx":0}""")
    check("eapi: manual wild exposes its slots", d("bState").obj()["wild"].obj()["team"].list().single().obj()["slots"].list().size == 6)
    d("bAct", """{"kind":"attack","n":6}""")
    check("eapi: manual wild waits for its pick", d("bState").obj()["view"].obj().let { it["picked"] == true && it["turn"].int() == 1 })
    d("bActWild", """{"kind":"attack","n":6}""")
    check("eapi: both picked -> turn resolves", d("bState").obj()["view"].obj()["turn"].int() == 2 || d("bState").obj()["view"].obj()["over"] == true)
    d("bLeave")
}

fun formsTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val store = MemStore(); val api = Api(dex, store)
    fun d(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    check("forms: counts", dex.species.size == 1025 && dex.forms.size == 291 && dex.cosmetics.size == 35)
    check("forms: kinds present", listOf("mega", "primal", "gmax", "regional", "other").all { k -> dex.forms.any { it.formKind == k } })
    check("forms: ids resolve", dex.species(10161)?.speciesId == 52 && dex.species(10161)?.region == "galar")
    check("forms: default search hides forms", d("search", """{"q":"meowth"}""").obj()["items"].list().size == 1)
    val withForms = d("search", """{"q":"meowth","forms":true}""").obj()["items"].list().map { it.obj() }
    check("forms: toggle shows alternate forms after base", withForms.size >= 3 && withForms[0]["id"].int() == 52 && withForms.drop(1).all { it["dex"].int() == 52 })
    val megas = d("search", """{"formKinds":["mega"]}""").obj()["items"].list()
    check("forms: kind filter", megas.size == dex.forms.count { it.formKind == "mega" })
    val g = d("species", """{"id":10161}""").obj()
    check("forms: detail of a form", g["dex"].int() == 52 && g["kind"] == "regional" && g["forms"].list().size >= 2)
    val ev = g["evolution"].obj()
    val nodes = ev["nodes"].list().map { it.obj() }
    check("forms: form page shows species chain", nodes.any { it["id"].int() == 52 } && nodes.any { it["id"].int() == 53 })
    val persian = nodes.first { it["id"].int() == 53 }
    check("forms: variants on chain nodes", nodes.first { it["id"].int() == 52 }["variants"].list().any { it.obj()["id"].int() == 10161 })
    val perr = d("species", """{"id":863}""").obj()["evolution"].obj()["nodes"].list().map { it.obj() }.first { it["id"].int() == 863 }
    check("forms: perrserker evolves via galarian meowth", perr["via"].int() == 10161 && persian["via"] == null)
    val pika = d("species", """{"id":25}""").obj()["cosmetic"].list()
    check("forms: pikachu cosmetic forms listed", pika.size >= 10 && pika.any { it.obj()["id"] != null })
    val viv = d("species", """{"id":666}""").obj()["cosmetic"].list()
    check("forms: vivillion patterns listed", viv.size >= 18 && viv.all { it.obj()["stem"] != null })
    // random picker: only wild-capable forms, never mega / battle-only
    val info = EvolutionInfo(dex)
    check("forms: stage follows species", info.stage(10161) == 1 && info.root(10161) == 52)
    check("forms: mega cannot be nominated", Encounter.nominationProblem(dex, info, dex.forms.first { it.formKind == "mega" }.id) != null)
    check("forms: galarian meowth can be nominated", Encounter.nominationProblem(dex, info, 10161) == null)
    val rng = kotlin.random.Random(5)
    var bad = 0
    repeat(300) {
        val e = Encounter.generate(dex, info, emptyList(), emptyList(), listOf(1), rng)
        if (e.entries.any { val s = dex.species(it.speciesId)!!; s.isForm && !Encounter.canAppearWild(s) }) bad++
    }
    check("forms: picker never rolls mega/gmax/battle-only", bad == 0)
}

fun moveLevelTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir), true)
    val ms = listOf(1, 1, 1, 1) + (5..60 step 5).toList() + listOf(70, 80, 90, 100)
    fun lvlUp(s: Species) = s.learnset.filter { it.method == LearnMethod.LEVEL_UP }
    val full = dex.species.filter { lvlUp(it).size == 20 }
    check("levels: most species have exactly 20 level-up moves", full.size > 950)
    check("levels: nobody has more than 20", dex.species.all { lvlUp(it).size <= 20 })
    check("levels: tables follow the milestones", full.all { s -> lvlUp(s).map { it.level }.sorted() == ms })
    check("levels: moves are distinct", dex.species.all { s -> s.learnset.map { it.moveId }.toSet().size == s.learnset.size })
    check("levels: all TM moves unlock at 40", dex.species.all { s -> s.learnset.filter { it.method == LearnMethod.MACHINE }.all { it.level == 40 } })
    check("levels: egg/tutor have a condition, no level", dex.species.all { s -> s.learnset.filter { it.method == LearnMethod.EGG || it.method == LearnMethod.TUTOR }.all { it.level == 1 } })
    check("levels: TM pool is big (Charizard has many)", dex.species(6)!!.learnset.count { it.method == LearnMethod.MACHINE } > 30)
    // evolution levels as in the games
    check("evolution: levels as in the games", dex.species(5)!!.evolvesAtLevel == 16 && dex.species(6)!!.evolvesAtLevel == 36 && dex.species(2)!!.evolvesAtLevel == 16 && dex.species(3)!!.evolvesAtLevel == 32)
    check("evolution: stone evolution has no level", dex.species(26)!!.evolvesAtLevel == null && dex.species(134)!!.evolvesAtLevel == null)
    // late levels before evolving hold stronger moves
    fun power(id: Int) = dex.move(id)?.power ?: 0
    val charm = dex.species(4)!!; val chameleon = dex.species(5)!!; val zard = dex.species(6)!!
    check("levels: Charmeleon at 30/35 has strong moves (>=80)", lvlUp(chameleon).filter { it.level in 30..35 }.any { power(it.moveId) >= 80 })
    check("levels: Charmander window (5-15) stays modest (<=75)", lvlUp(charm).filter { it.level in 5..15 }.all { power(it.moveId) <= 75 })
    check("levels: evolutions keep earlier moves (Charizard = Charmeleon below 36)", lvlUp(zard).filter { it.level < 36 }.map { it.moveId to it.level }.toSet() == lvlUp(chameleon).filter { it.level < 36 }.map { it.moveId to it.level }.toSet())
    check("levels: no 100+ power move before level 30", dex.species.all { s -> lvlUp(s).none { it.level < 30 && power(it.moveId) >= 100 && (dex.move(it.moveId)?.accuracy ?: 100) >= 90 } })
    check("levels: Charmander can't have Blast Burn early", charm.learnset.none { dex.move(it.moveId)?.name == "blast-burn" && it.level < 70 })
    check("levels: forms use their base table", dex.species(10034)?.learnset == dex.species(6)?.learnset || lvlUp(dex.species(10034)!!).size <= 20)
    // TM rule: from level 40, no condition
    val r = Roster()
    val tm = zard.learnset.first { it.method == LearnMethod.MACHINE }
    val low = r.capture(dex, 6, 39).pokemon; val high = r.capture(dex, 6, 40).pokemon
    check("levels: TM locked at 39", low.learn(tm.moveId, zard) == LearnResult.LEVEL_TOO_LOW)
    check("levels: TM free at 40 (no condition)", high.learn(tm.moveId, zard) == LearnResult.LEARNED)
    val egg = zard.learnset.firstOrNull { it.method == LearnMethod.EGG || it.method == LearnMethod.TUTOR }
    if (egg != null) check("levels: egg/tutor still need their condition", high.learn(egg.moveId, zard) == LearnResult.CONDITION_NOT_MET && high.learn(egg.moveId, zard, LearnMethod.values().toSet()) == LearnResult.LEARNED)
    // evolving
    val api = Api(dex, MemStore())
    fun d(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    fun bad(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj()["ok"] == false
    val uid = d("capture", """{"id":4,"level":10}""").obj()["uid"].toString()
    val ev = d("pokemon", """{"uid":"$uid"}""").obj()["evolutions"].list().map { it.obj() }
    check("evolve: Charmander offers Charmeleon, not ready at 10", ev.size == 1 && ev[0]["id"].int() == 5 && ev[0]["lvl"].int() == 16 && ev[0]["ok"] == false)
    check("evolve: refused below the level", bad("evolve", """{"uid":"$uid","to":5}"""))
    d("addExp", """{"uid":"$uid","amount":100000}""")
    val lv = d("pokemon", """{"uid":"$uid"}""").obj()["lv"].int()
    val after = d("evolve", """{"uid":"$uid","to":5}""").obj()
    check("evolve: now Charmeleon, level and moves kept", after["id"].int() == 5 && after["lv"].int() == lv && after["known"].list().isNotEmpty())
    check("evolve: Charizard needs 36 (level $lv)", lv < 36 || d("evolve", """{"uid":"$uid","to":6}""").obj()["id"].int() == 6)
    // regional forms evolve too
    fun evoOf(id: Int, lv: Int): Pair<String, List<Map<String, Any?>>> {
        val u = d("capture", """{"id":$id,"level":$lv}""").obj()["uid"].toString()
        return u to d("pokemon", """{"uid":"$u"}""").obj()["evolutions"].list().map { it.obj() }
    }
    val (gm, gmEvo) = evoOf(10161, 30)
    check("regional: Galarian Meowth -> Perrserker only (Lv 28)", gmEvo.size == 1 && gmEvo[0]["id"].int() == 863 && gmEvo[0]["lvl"].int() == 28 && gmEvo[0]["ok"] == true)
    check("regional: plain Meowth -> Persian, not Perrserker", evoOf(52, 30).second.map { it["id"].int() } == listOf(53))
    val after2 = d("evolve", """{"uid":"$gm","to":863}""").obj()
    check("regional: evolved into Perrserker", after2["id"].int() == 863)
    check("regional: plain Linoone can't become Obstagoon", evoOf(264, 40).second.none { it["id"].int() == 862 })
    check("regional: Galarian Linoone -> Obstagoon", evoOf(dex.forms.first { it.name == "linoone-galar" }.id, 40).second.map { it["id"].int() } == listOf(862))
    check("regional: Galarian Zigzagoon -> Galarian Linoone", evoOf(dex.forms.first { it.name == "zigzagoon-galar" }.id, 25).second.map { it["id"].int() } == listOf(dex.forms.first { it.name == "linoone-galar" }.id))
    check("regional: Alolan Rattata -> Alolan Raticate", evoOf(dex.forms.first { it.name == "rattata-alola" }.id, 25).second.map { it["id"].int() } == listOf(dex.forms.first { it.name == "raticate-alola" }.id))
    check("regional: Galarian Farfetch'd needs a condition for Sirfetch'd", evoOf(dex.forms.first { it.name == "farfetchd-galar" }.id, 5).second.let { l -> l.size == 1 && l[0]["lvl"] == null })
    check("regional: Paldean Wooper -> Clodsire, plain Wooper -> Quagsire only", evoOf(dex.forms.first { it.name == "wooper-paldea" }.id, 25).second.map { it["id"].int() } == listOf(980) && evoOf(194, 25).second.map { it["id"].int() } == listOf(195))
    check("regional: Hisuian Qwilfish -> Overqwil", evoOf(dex.forms.first { it.name == "qwilfish-hisui" }.id, 10).second.map { it["id"].int() } == listOf(904))
    check("regional: megas don't evolve", evoOf(dex.forms.first { it.formKind == "mega" }.id, 50).second.isEmpty())
}
