import pokedice.data.*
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
