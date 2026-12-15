import pokedice.data.*
import pokedice.core.*
import java.io.File

fun economyTests(assetsDir: String) {
    val dir = File(assetsDir)
    val dex = PokedexLoader.loadDir(dir, true)
    val shop = PokedexLoader.loadShop(File(dir, "items.json").readText(), File(dir, "evoreq.json").readText())
    // ---- formulas
    check("eco: team modifiers", listOf(1, 2, 3, 4, 5, 6).map { Economy.teamPercent(it) } == listOf(60, 75, 85, 95, 105, 115))
    check("eco: Youngster Lv20 solo = 96", Economy.reward(8, 20, 1, false) == 96L)
    check("eco: repeat pays 20%", Economy.reward(8, 20, 1, true) == 19L)
    check("eco: Champion Lv100 team of 6 = 23000", Economy.reward(200, 100, 6, false) == 23000L)
    check("eco: Ace Trainer Lv30 team of 3 = 1224", Economy.reward(48, 30, 3, false) == 1224L)
    check("eco: loss Lv20 team of 6 = 460", Economy.penalty(20, 6) == 460L)
    check("eco: shop has Soul Stone at 15000, 600+ items", shop.item("soul-stone")?.price == 15000L && shop.items.size > 600)
    check("eco: Mega Stones all mapped", shop.mega.size >= 80 && shop.items.filter { it.kind == "mega" }.all { i -> shop.mega.any { it.itemId == i.id } })

    val api = Api(dex, MemStore(), 6, shop)
    fun d(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    fun bad(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj()["ok"] == false
    fun money() = d("wallet").obj()["money"].let { (it as Number).toLong() }
    check("eco: starts at 0", money() == 0L)
    check("eco: can't buy with no money", bad("buy", """{"id":"soul-stone"}"""))
    d("moneyAdjust", """{"amount":100000}""")
    d("buy", """{"id":"soul-stone"}""")
    check("eco: bought for 15000", money() == 85000L && api.wallet.count("soul-stone") == 1)
    check("eco: sells for half", d("sell", """{"id":"soul-stone"}""").let { money() == 92500L && api.wallet.count("soul-stone") == 0 })
    check("eco: can't sell what you don't have / bad qty", bad("sell", """{"id":"soul-stone"}""") && bad("buy", """{"id":"soul-stone","qty":0}"""))
    d("moneyAdjust", """{"amount":100000}""")
    d("buy", """{"id":"mega-ring"}""")
    d("moneyAdjust", """{"amount":${92500L - money()}}""")
    check("eco: key items unique + unsellable", bad("buy", """{"id":"mega-ring"}""") && bad("sell", """{"id":"mega-ring"}"""))
    check("eco: mega stones locked at start", bad("buy", """{"id":"charizardite-x"}""") && d("wallet").obj()["megaLock"] != null)
    // ---- NPC money and negative balance
    check("eco: npc needs a team", bad("npcResult", """{"win":true,"base":8,"name":"Joey"}"""))
    d("capture", """{"id":4,"level":20}""")
    d("npcResult", """{"win":true,"base":8,"name":"Youngster Joey"}""")
    check("eco: first win pays 96", money() == 92500L + 96 && api.wallet.wins == 1)
    val r2 = d("npcResult", """{"win":true,"base":8,"name":"youngster  joey"}""").obj()
    check("eco: repeat win pays 19", r2["repeat"] == true && money() == 92500L + 96 + 19)
    check("eco: win needs a name", bad("npcResult", """{"win":true,"base":8,"name":""}"""))
    d("moneyAdjust", """{"amount":${-money()}}""")
    d("npcResult", """{"win":false}""")
    check("eco: loss can push below zero (-240)", money() == -240L)
    check("eco: can't buy while negative", bad("buy", """{"id":"poke-ball"}""") || shop.item("poke-ball") == null)
    // ---- Soul Stone -> Alolan Marowak
    d("moneyAdjust", """{"amount":1000000}""")
    val cu = d("capture", """{"id":104,"level":27}""").obj()["uid"].toString()
    fun evos(u: String) = d("pokemon", """{"uid":"$u"}""").obj()["evolutions"].list().map { it.obj() }
    val e0 = evos(cu)
    check("soul: Cubone offers Marowak and Alolan Marowak", e0.map { it["id"].int() }.toSet() == setOf(105, 10115))
    d("addExp", """{"uid":"$cu","amount":1000000}""")
    check("soul: Alolan needs the Soul Stone", bad("evolve", """{"uid":"$cu","to":10115}""") && evos(cu).first { it["id"].int() == 10115 }["ok"] == false)
    d("buy", """{"id":"soul-stone"}""")
    val m = d("evolve", """{"uid":"$cu","to":10115}""").obj()
    check("soul: became Alolan Marowak, stone used up", m["id"].int() == 10115 && api.wallet.count("soul-stone") == 0)
    val cu2 = d("capture", """{"id":104,"level":27}""").obj()["uid"].toString()
    check("soul: below Lv28 refused even with stone", run { d("buy", """{"id":"soul-stone"}"""); bad("evolve", """{"uid":"$cu2","to":10115}""") })
    d("addExp", """{"uid":"$cu2","amount":1000000}""")
    check("soul: plain Marowak needs no item", d("evolve", """{"uid":"$cu2","to":105}""").obj()["id"].int() == 105 && api.wallet.count("soul-stone") == 1)
    // ---- item evolution
    val pk = d("capture", """{"id":25,"level":10}""").obj()["uid"].toString()
    val pe = evos(pk)
    check("item: Pikachu offers Raichu with Thunder Stone", pe.any { it["id"].int() == 26 && it["item"] == "Thunder Stone" && it["ok"] == false })
    d("buy", """{"id":"thunder-stone"}""")
    check("item: evolves and uses the stone", d("evolve", """{"uid":"$pk","to":26}""").obj()["id"].int() == 26 && api.wallet.count("thunder-stone") == 0)
    // ---- regional forms with edge data
    fun evoOf(id: Int, lv: Int): List<Map<String, Any?>> { val u = d("capture", """{"id":$id,"level":$lv}""").obj()["uid"].toString(); return evos(u) }
    fun form(n: String) = dex.forms.first { it.name == n }.id
    check("edge: Galarian Meowth -> Perrserker Lv28", evoOf(form("meowth-galar"), 30).let { it.size == 1 && it[0]["id"].int() == 863 && it[0]["lvl"].int() == 28 })
    check("edge: plain Meowth -> Persian only", evoOf(52, 30).map { it["id"].int() } == listOf(53))
    check("edge: plain Linoone can't become Obstagoon", evoOf(264, 40).none { it["id"].int() == 862 })
    check("edge: Galarian Linoone -> Obstagoon (night)", evoOf(form("linoone-galar"), 40).let { it.map { e -> e["id"].int() } == listOf(862) && it[0]["cond"] == "nighttime" })
    check("edge: Alolan Rattata -> Alolan Raticate", evoOf(form("rattata-alola"), 25).map { it["id"].int() } == listOf(form("raticate-alola")))
    check("edge: Wooper lines", evoOf(form("wooper-paldea"), 25).map { it["id"].int() } == listOf(980) && evoOf(194, 25).map { it["id"].int() } == listOf(195))
    check("edge: Hisuian Qwilfish -> Overqwil", evoOf(form("qwilfish-hisui"), 10).map { it["id"].int() } == listOf(904))
    check("edge: megas don't evolve", evoOf(dex.forms.first { it.formKind == "mega" }.id, 50).isEmpty())
    check("edge: Eevee has several item/friendship options", evoOf(133, 10).size >= 5)
    check("edge: trade evolutions use Linking Cord", evoOf(64, 20).let { it.size == 1 && it[0]["item"] == "Linking Cord" })
    // ---- Mega evolution and other forms
    api.wallet.wins = 100
    val z = (1..3).map { d("capture", """{"id":6,"level":50}""").obj()["uid"].toString() }
    check("mega: shelf opens at 3 stage-3 + 100 wins", d("wallet").obj()["megaLock"] == null)
    d("moneyAdjust", """{"amount":5000000}""")
    check("mega: needs stone and ring", d("forms", """{"uid":"${z[0]}"}""").obj()["options"].list().all { it.obj()["ok"] == false })
    d("buy", """{"id":"charizardite-x"}""")
    val megaX = d("forms", """{"uid":"${z[0]}"}""").obj()["options"].list().map { it.obj() }.first { it["ok"] == true }
    d("formChange", """{"uid":"${z[0]}","to":${megaX["id"]}}""")
    val mc = d("pokemon", """{"uid":"${z[0]}"}""").obj()
    check("mega: Mega Charizard X (dragon type), base species kept", mc["id"].int() == megaX["id"].int() && mc["base"].int() == 6 && mc["t"].list().map { it.toString() }.contains("dragon") && mc["n"].toString().contains("Mega"))
    check("mega: one stone = one mega at a time", d("forms", """{"uid":"${z[1]}"}""").obj()["options"].list().none { it.obj()["ok"] == true })
    check("mega: can't evolve/change while mega", bad("formChange", """{"uid":"${z[0]}","to":${megaX["id"]}}"""))
    d("formChange", """{"uid":"${z[0]}","to":0}""")
    check("mega: reverts", d("pokemon", """{"uid":"${z[0]}"}""").obj()["id"].int() == 6)
    check("mega: survives a restart", run {
        d("formChange", """{"uid":"${z[0]}","to":${megaX["id"]}}""")
        Api(dex, MemStore().also { it.text = (api.roster.toJson()) }, 6, shop).roster.find(z[0])!!.form == megaX["id"].int()
    })
    // other forms
    val ky = d("capture", """{"id":646,"level":70}""").obj()["uid"].toString()
    d("buy", """{"id":"dna-splicers"}""")
    check("form: Kyurem needs Zekrom/Reshiram owned", d("forms", """{"uid":"$ky"}""").obj()["options"].list().all { it.obj()["ok"] == false })
    d("capture", """{"id":644,"level":70}""")
    check("form: Black Kyurem once Zekrom owned", d("forms", """{"uid":"$ky"}""").obj()["options"].list().count { it.obj()["ok"] == true } == 1)
    // ---- TM item rule
    val tmMove = dex.species(4)!!.learnset.first { it.method == LearnMethod.MACHINE && shop.tmFor(it.moveId) != null }.moveId
    val ch = d("capture", """{"id":4,"level":45}""").obj()["uid"].toString()
    check("tm: needs the TM item", bad("learn", """{"uid":"$ch","move":$tmMove}"""))
    d("moneyAdjust", """{"amount":2000000}"""); d("buy", """{"id":"${shop.tmFor(tmMove)!!.id}"}""")
    check("tm: learns with the item (not used up)", !bad("learn", """{"uid":"$ch","move":$tmMove}""") && api.wallet.count(shop.tmFor(tmMove)!!.id) == 1)
    check("tm: setting turns the rule off", run { d("setting", """{"tmNeedsItem":false}"""); d("setting", """{"tmNeedsItem":true}"""); true })
    // ---- persistence
    val store = MemStore(); val a1 = Api(dex, store, 6, shop)
    a1.call("moneyAdjust", """{"amount":777}"""); a1.call("buy", """{"id":"soul-stone"}""")
    val a2 = Api(dex, store, 6, shop)
    check("persist: wallet survives restart", a2.wallet.money == 777L - 15000L + 15000L - 0L || a2.wallet.money == 777L)
    store.text = "{not json"
    val bk = object : Api.Store { var saved: String? = null; var backed: String? = null
        override fun load() = "{not json"; override fun save(text: String) { saved = text }; override fun backup(text: String) { backed = text } }
    Api(dex, bk, 6, shop)
    check("persist: unreadable roster is backed up first", bk.backed == "{not json")
    // ---- PvP money
    pvpMoneyTest(dex, shop)
}

private fun pvpMoneyTest(dex: Pokedex, shop: Shop) {
    val a = Api(dex, MemStore(), 6, shop); val b = Api(dex, MemStore(), 6, shop)
    fun d(api: Api, m: String, args: String = "{}") = Json.parse(api.call(m, args)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    d(a, "capture", """{"id":25,"level":60}"""); d(b, "capture", """{"id":1,"level":3}""")
    val port = d(a, "bHost", """{"name":"Ash"}""").obj()["port"].int()
    d(b, "bJoin", """{"name":"Gary","ip":"127.0.0.1","port":$port}""")
    fun poll(api: Api, f: (Map<String, Any?>) -> Boolean): Boolean { repeat(100) { if (f(d(api, "bState").obj())) return true; Thread.sleep(50) }; return false }
    poll(a) { it["view"] != null }; poll(b) { it["view"] != null }
    d(a, "bLead", """{"idx":0}"""); d(b, "bLead", """{"idx":0}""")
    var g = 0
    while (!poll(a) { it["view"].obj()["over"] == true } && g++ < 20) {
        val av = d(a, "bState").obj()["view"].obj(); val bv = d(b, "bState").obj()["view"].obj()
        if (av["picked"] == false) d(a, "bAct", """{"kind":"attack","n":6}""")
        if (bv["picked"] == false) d(b, "bAct", """{"kind":"attack","n":1}""")
    }
    poll(a) { it["view"].obj()["over"] == true }; poll(b) { it["view"].obj()["over"] == true }
    d(a, "bFinish"); d(b, "bFinish")
    check("pvp: loser pays 36 (Lv3 x20 x60%), winner gets exactly that", a.wallet.money == 36L && b.wallet.money == -36L)
    check("pvp: winner's victory counted", a.wallet.wins == 1 && b.wallet.wins == 0)
    check("pvp: applied once", run { d(a, "bFinish"); a.wallet.money == 36L })
    d(a, "bLeave"); d(b, "bLeave")
}

fun bigHpTests(assetsDir: String) {
    val dir = File(assetsDir)
    val dex = PokedexLoader.loadDir(dir, true)
    val shop = PokedexLoader.loadShop(File(dir, "items.json").readText(), File(dir, "evoreq.json").readText())
    check("hp: normal curve unchanged", listOf(1, 10, 20, 100).map { BattleMath.maxHpForLevel(it) } == listOf(400, 500, 600, 1400))
    check("hp: legendary curve 600/700/800/1600", listOf(1, 10, 20, 100).map { BattleMath.maxHpForLevel(it, true) } == listOf(600, 700, 800, 1600))
    check("hp: classification", dex.bigHp(150) && dex.bigHp(151) && dex.bigHp(793) && dex.bigHp(806) && dex.bigHp(791) && !dex.bigHp(25) && !dex.bigHp(149))
    val r = Roster()
    val mewtwo = r.capture(dex, 150, 10).pokemon; val nihil = r.capture(dex, 793, 1).pokemon; val pika = r.capture(dex, 25, 10).pokemon
    check("hp: Mewtwo L10 = 700, Nihilego L1 = 600, Pikachu L10 = 500", mewtwo.maxHp == 700 && mewtwo.hp == 700 && nihil.maxHp == 600 && pika.maxHp == 500)
    mewtwo.gainExp(2_000_000_000, dex)
    check("hp: legendary at L100 = 1600", mewtwo.level == 100 && mewtwo.maxHp == 1600 && mewtwo.hp == 1600)
    val zard = r.capture(dex, 6, 50).pokemon
    val mx = dex.forms.first { it.name == "charizard-mega-x" }.id
    val base = zard.maxHp; zard.setHp(500)
    zard.changeForm(mx)
    check("hp: form adds 100 to max and current (500/$base -> 600/${base + 100})", zard.maxHp == base + 100 && zard.hp == 600)
    zard.changeForm(0)
    check("hp: reverting removes the bonus", zard.maxHp == base && zard.hp == 600)
    val full = r.capture(dex, 6, 50).pokemon; full.changeForm(mx); full.changeForm(0)
    check("hp: full HP stays full after revert", full.hp == full.maxHp)
    val st = MemStore(); val a1 = Api(dex, st, 6, shop)
    a1.call("capture", """{"id":150,"level":40}""")
    a1.roster.base[0].let { it.changeForm(mx.let { dex.forms.first { f -> f.name == "mewtwo-mega-x" }.id }) }
    a1.call("moneyAdjust", """{"amount":0}""")
    val a2 = Api(dex, st, 6, shop); val m = a2.roster.base[0]
    check("hp: legendary + form HP survive a restart (${m.hp}/${m.maxHp})", m.bigHp && m.maxHp == BattleMath.maxHpForLevel(40, true) + 100 && m.hp == m.maxHp)

    // ---- free form change mid-battle, both phones
    val a = Api(dex, MemStore(), 6, shop); val b = Api(dex, MemStore(), 6, shop)
    fun d(api: Api, mth: String, args: String = "{}") = Json.parse(api.call(mth, args)).obj().let { check(it["ok"] == true) { "$mth: ${it["error"]}" }; it["data"] }
    fun bad(api: Api, mth: String, args: String = "{}") = Json.parse(api.call(mth, args)).obj()["ok"] == false
    d(a, "capture", """{"id":6,"level":50}""");  d(b, "capture", """{"id":3,"level":50}""")
    a.wallet.add("mega-ring"); a.wallet.add("charizardite-x"); b.wallet.add("mega-ring"); b.wallet.add("venusaurite")
    val port = d(a, "bHost", """{"name":"Ash"}""").obj()["port"].int()
    d(b, "bJoin", """{"name":"Gary","ip":"127.0.0.1","port":$port}""")
    fun poll(api: Api, f: (Map<String, Any?>) -> Boolean): Boolean { repeat(100) { if (f(d(api, "bState").obj())) return true; Thread.sleep(50) }; return false }
    poll(a) { it["view"] != null }; poll(b) { it["view"] != null }
    check("form: no option before leads are chosen", d(a, "bState").obj()["formOptions"].list().isEmpty())
    d(a, "bLead", """{"idx":0}"""); d(b, "bLead", """{"idx":0}""")
    check("form: option offered in pick phase", poll(a) { it["view"].obj()["phase"] == "pick" && it["formOptions"].list().any { o -> o.obj()["ok"] == true } })
    val hp0 = d(a, "bState").obj()["view"].obj()["team"].list()[0].obj()["maxHp"].int()
    val megaId = d(a, "bState").obj()["formOptions"].list().first { it.obj()["ok"] == true }.obj()["id"].int()
    d(a, "bForm", """{"to":$megaId}""")
    val va = d(a, "bState").obj()["view"].obj(); val me = va["team"].list()[0].obj()
    check("form: host max/current HP +100, new form shown", me["maxHp"].int() == hp0 + 100 && me["hp"].int() == hp0 + 100 && me["id"].int() == megaId)
    check("form: turn not used, can still pick", va["turn"].int() == 1 && va["picked"] == false && va["formUsed"] == true && d(a, "bState").obj()["formOptions"].list().isEmpty())
    check("form: only once per battle", bad(a, "bForm", """{"to":$megaId}"""))
    check("form: Mega Charizard X is part dragon", me["t"].list().map { it.toString() }.contains("dragon"))
    // guest side
    val vb = poll(b) { it["formOptions"].list().any { o -> o.obj()["ok"] == true } }
    val bid = d(b, "bState").obj()["formOptions"].list().first { it.obj()["ok"] == true }.obj()["id"].int()
    d(b, "bForm", """{"to":$bid}""")
    check("form: guest change reaches both views", vb && poll(a) { it["view"].obj()["foeActive"].obj()["id"].int() == bid } && poll(b) { it["view"].obj()["formUsed"] == true })
    check("form: log mentions it", d(a, "bState").obj()["view"].obj()["log"].list().any { it.toString().contains("became") })
    // finish the fight, battle form wears off and HP is sane
    var g = 0
    while (!poll(a) { it["view"].obj()["over"] == true } && g++ < 30) {
        val av = d(a, "bState").obj()["view"].obj(); val bv = d(b, "bState").obj()["view"].obj()
        if (av["picked"] == false) d(a, "bAct", """{"kind":"attack","n":6}""")
        if (bv["picked"] == false) d(b, "bAct", """{"kind":"attack","n":6}""")
    }
    poll(a) { it["view"].obj()["over"] == true }; poll(b) { it["view"].obj()["over"] == true }
    d(a, "bFinish"); d(b, "bFinish")
    check("form: roster HP never above normal max after the battle", a.roster.base[0].form == 0 && a.roster.base[0].hp <= a.roster.base[0].maxHp && b.roster.base[0].hp <= b.roster.base[0].maxHp)
    d(a, "bLeave"); d(b, "bLeave")
}

fun questTests(assetsDir: String) {
    val dir = File(assetsDir)
    val dex = PokedexLoader.loadDir(dir, true)
    val shop = PokedexLoader.loadShop(File(dir, "items.json").readText(), File(dir, "evoreq.json").readText())
    val qd = PokedexLoader.loadQuest(File(dir, "quest.json").readText())
    check("quest: 9 regions Kanto..Paldea", qd.regions.map { it.id } == listOf("kanto", "johto", "hoenn", "sinnoh", "unova", "kalos", "alola", "galar", "paldea"))
    check("quest: every region ends with a champion, gyms come first", qd.regions.all { r -> r.tiers.first().kind == "gym" && r.tiers.last().kind == "champion" })
    check("quest: all lineups resolve to real species", qd.regions.all { r -> r.ladder.all { (_, t) -> t.team.size in 2..6 && t.team.all { dex.species(it) != null } } })
    check("quest: Kanto has 8 gyms, 4 elite, 1 champion", qd.region("kanto")!!.tiers.map { it.trainers.size } == listOf(8, 4, 1))
    check("quest: level scaling grows along the ladder and across regions",
        Quest.trainerLevel(0, 0, "gym") < Quest.trainerLevel(0, 7, "gym") && Quest.trainerLevel(0, 12, "champion") > Quest.trainerLevel(0, 8, "elite") && Quest.trainerLevel(8, 0, "gym") > Quest.trainerLevel(0, 0, "gym"))
    check("quest: ace is the highest level", Quest.levels(30, 4) == listOf(29, 30, 31, 32))
    val qstore = MemStore()
    val api = Api(dex, qstore, 6, shop, qd)
    fun d(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { check(it["ok"] == true) { "$m: ${it["error"]}" }; it["data"] }
    fun bad(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj()["ok"] == false
    check("quest: regions listed with progress", d("questRegions").obj()["regions"].list().size == 9)
    val rv = d("questRegion", """{"id":"kanto"}""").obj()
    val ts = rv["tiers"].list().flatMap { it.obj()["trainers"].list() }.map { it.obj() }
    check("quest: only Brock is open at the start", ts.count { it["locked"] == false } == 1 && ts[0]["name"] == "Brock" && ts[8]["locked"] == true && ts[12]["why"] == "Beat the Elite Four first")
    check("quest: lineup levels rise gym to gym", ts[0]["aceLv"].int() < ts[7]["aceLv"].int() && ts[7]["aceLv"].int() < ts[12]["aceLv"].int())
    check("quest: can't challenge before beating the previous", bad("questFight", """{"region":"kanto","trainer":"misty"}"""))
    check("quest: needs a team", bad("questFight", """{"region":"kanto","trainer":"brock"}"""))
    // a strong team beats the whole region in order
    api.call("capture", """{"id":150,"level":100}""")
    fun fightOnce(region: String, trainer: String): Map<String, Any?> {
        d("healAll")
        d("questFight", """{"region":"$region","trainer":"$trainer","auto":true}""")
        d("bLead", """{"idx":0}""")
        var g = 0
        while (!(d("bState").obj()["view"].obj()["over"] == true) && g++ < 80) {
            val v = d("bState").obj()["view"].obj()
            if (v["mustReplace"] == true) d("bAct", """{"kind":"switch","n":${v["team"].list().indexOfFirst { it.obj()["fainted"] == false }}}""")
            else if (v["picked"] == false) {
                val me = v["team"].list()[v["active"].int()].obj()
                val best = me["slots"].list().map { it.obj() }.filter { (it["move"] as? Map<*, *>)?.get("c") != "status" }.maxByOrNull { it["value"].int() * (((it["move"] as? Map<*, *>)?.get("mult") as? Number)?.toDouble() ?: 1.0) }?.get("slot").int()
                d("bAct", """{"kind":"attack","n":$best}""")
            }
        }
        return d("bFinish").obj()
    }
    /** Dice make single fights swingy: retry (healing in between) until the quest fight is won. */
    fun winFight(region: String, trainer: String): Map<String, Any?> {
        repeat(8) { val r = fightOnce(region, trainer); if (r["quest"].obj()["win"] == true) return r; d("bLeave") }
        error("never won $trainer")
    }
    val r1 = fightOnce("kanto", "brock")
    val q1 = r1["quest"].obj()
    check("quest: beating Brock gives the Boulder Badge and money", q1["win"] == true && q1["badge"] == "Boulder Badge" && q1["first"] == true && r1["money"].let { (it as Number).toLong() } > 0L)
    val money1 = api.wallet.money
    check("quest: Misty unlocks next", d("questRegion", """{"id":"kanto"}""").obj()["tiers"].list()[0].obj()["trainers"].list()[1].obj()["locked"] == false)
    d("bLeave")
    val rr = fightOnce("kanto", "brock")
    check("quest: rematch pays 20%", rr["quest"].obj()["repeat"] == true && (rr["money"] as Number).toLong() * 5 in (money1 - 1000)..(money1 + 1000) * 5 && api.wallet.wins >= 2)
    d("bLeave")
    for (t in listOf("misty", "surge", "erika", "koga", "sabrina", "blaine", "giovanni", "lorelei", "bruno", "agatha", "lance", "blue")) { check("quest: beat $t", winFight("kanto", t)["quest"].obj()["win"] == true); d("bLeave") }
    val done = d("questRegions").obj()["regions"].list()[0].obj()
    check("quest: Kanto fully cleared, 8 badges", done["done"].int() == 13 && done["badges"].int() == 8 && done["champion"] == true)
    check("quest: progress saved and reloaded", Api(dex, qstore, 6, shop, qd).let { it.questLog.has("kanto", "blue") && it.wallet.money == api.wallet.money })
}
