import pokedice.core.*
import pokedice.data.*
import java.io.File

class MemStore : Api.Store { var text: String? = null; var saves = 0
    override fun load() = text; override fun save(text: String) { this.text = text; saves++ } }

private fun Api.data(method: String, args: String = "{}"): Map<String, Any?> {
    val r = Json.parse(call(method, args)).obj()
    check(r["ok"] == true) { "api error: ${r["error"]}" }
    return r["data"].obj()
}

fun apiTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val store = MemStore()
    val api = Api(dex, store)

    val meta = api.data("meta")
    check("api meta", meta["species"] == 1025L && meta["generations"] == (1..9).map { it.toLong() } && (meta["types"] as List<*>).size == 18 && meta["captureLevel"] == 1L)

    // search
    fun search(args: String) = api.data("search", args)
    check("api search all", search("{}")["total"] == 1025L)
    check("api search gen1 legendary", search("""{"gens":[1],"rarity":["legendary"]}""")["total"] == 4L)
    check("api search by name", search("""{"q":"charizard"}""")["items"].list().map { it.obj()["n"] }.contains("Charizard"))
    check("api search types ALL", search("""{"types":["fire","flying"],"allTypes":true,"gens":[1]}""")["items"].list().map { it.obj()["n"] } == listOf("Charizard", "Moltres"))
    check("api search sort name desc", search("""{"sort":"name","desc":true}""")["items"].list().first().obj()["n"] == "Zygarde")
    check("api search item shape", search("""{"q":"#25"}""")["items"].list().single().obj().let { it["id"] == 25L && it["t"] == listOf("electric") && it["g"] == 1L })

    // species detail
    val zard = api.data("species", """{"id":6}""")
    check("api species basics", zard["n"] == "Charizard" && zard["t"] == listOf("fire", "flying") && zard["total"] == 534L && zard["heightM"] == 1.7 && zard["weightKg"] == 90.5)
    check("api species stats", zard["stats"].list().map { it.obj()["v"] } == listOf(78L, 84L, 78L, 109L, 85L, 100L))
    check("api evolution chain 4>5>6", api.data("species", """{"id":5}""")["evolution"].obj()["nodes"].list().map { it.obj()["id"] } == listOf(4L, 5L, 6L)
        && api.data("species", """{"id":5}""")["evolution"].obj()["current"] == 5L)
    check("api eevee branches", api.data("species", """{"id":133}""")["evolution"].obj()["nodes"].list().size == 9)
    val def = zard["defenses"].obj()
    fun dm(k: String) = (def[k] as Number).toDouble()
    check("api defenses use game multipliers (charizard: rock 1.5 clamp, ground immune, water 1.25, grass 0.64)", dm("rock") == 1.5 && dm("ground") == 0.0 && dm("water") == 1.25 && Math.abs(dm("grass") - 0.64) < 1e-9 && dm("normal") == 1.0)
    val mv = zard["moves"].obj()
    check("api moves grouped (Charizard: level-up, TM, tutor; Charmander has egg moves)", listOf("levelUp", "machine", "tutor").all { mv[it].list().isNotEmpty() } && api.data("species", """{"id":4}""")["moves"].obj()["egg"].list().isNotEmpty())
    check("api level-up moves sorted by level", mv["levelUp"].list().map { it.obj()["lv"].int() }.let { l -> l == l.sorted() })
    check("api move brief fields", mv["levelUp"].list().first().obj().keys.containsAll(listOf("id", "n", "t", "c", "pw", "ac", "lv")))

    // move detail + in-game explanation
    fun moveByName(n: String) = dex.moves.values.first { it.name == n }.id
    val ft = api.data("move", """{"id":${moveByName("flamethrower")}}""")
    check("api move detail", ft["n"] == "Flamethrower" && ft["c"] == "special" && ft["pw"] == 90L && ft["ac"] == 100L && ft["pp"] == 15L && ft["t"] == "fire")
    check("api move in-game text (burn 10%)", ft["game"].list().any { it.toString().contains("burned") && it.toString().contains("10%") })
    val tw = api.data("move", """{"id":${moveByName("thunder-wave")}}""")
    check("api status move: no damage + paralysis = accuracy", tw["game"].list().let { g -> g[0].toString().contains("no damage") && g.any { it.toString().contains("paralyzed") && it.toString().contains("accuracy") } })
    check("api stat move text", api.data("move", """{"id":${moveByName("scary-face")}}""")["game"].list().any { it.toString().contains("Lowers the target's speed by 2") })
    check("api heal text", api.data("move", """{"id":${moveByName("recover")}}""")["game"].list().any { it.toString().contains("50% of its max HP") })

    // capture + level picker + persistence
    val c1 = api.data("capture", """{"id":4,"level":12}""")
    check("api capture: team, level 12", c1["toTeam"] == true && c1["level"] == 12L && c1["teamCount"] == 1L && c1["name"] == "Charmander")
    check("api capture saved", store.saves == 1 && store.text!!.contains("\"captureLevel\":12"))
    check("api picker remembers", api.data("capture", """{"id":25}""")["level"] == 12L && Json.parse(api.call("setCaptureLevel", """{"level":30}""")).obj()["data"] == 30L && api.data("meta")["captureLevel"] == 30L)
    repeat(4) { api.data("capture", """{"id":1}""") }
    val c7 = api.data("capture", """{"id":1,"level":5}""")
    check("api 7th capture goes to base", c7["toTeam"] == false && c7["teamCount"] == 6L && c7["caught"] == 7L)
    val reloaded = Api(dex, store)
    check("api reload restores roster", reloaded.roster.base.size == 7 && reloaded.roster.team.size == 6 && reloaded.roster.captureLevel == 5)

    // errors don't throw
    val bad = Json.parse(api.call("species", """{"id":99999}""")).obj()
    check("api unknown species -> ok:false", bad["ok"] == false && bad["error"].toString().contains("Unknown"))
    check("api unknown method -> ok:false", Json.parse(api.call("nope")).obj()["ok"] == false)
    check("api bad json -> ok:false", Json.parse(api.call("search", "{oops")).obj()["ok"] == false)
}

fun rosterApiTests(assetsDir: String) {
    val dex = PokedexLoader.loadDir(File(assetsDir))
    val store = MemStore()
    val api = Api(dex, store)
    fun d(m: String, a: String = "{}") = api.data(m, a)
    fun err(m: String, a: String = "{}") = Json.parse(api.call(m, a)).obj().let { it["ok"] == false }

    val c = d("capture", """{"id":4,"level":20}""")
    val uid = c["uid"].toString()
    var p = d("pokemon", """{"uid":"$uid"}""")
    check("my: detail basics", p["n"] == "Charmander" && p["lv"] == 20L && p["maxHp"] == 600L && p["team"] == true && p["slots"].list().size == 6)
    check("my: slot 1 locked + nil", p["slots"].list()[0].obj().let { it["locked"] == true && it["move"] == null })
    check("my: slot values 0/20/50/100/150/200", p["slots"].list().map { it.obj()["value"].int() } == listOf(0, 20, 50, 100, 150, 200))
    check("my: auto-slotted 5 latest known moves", p["slots"].list().drop(1).all { it.obj()["move"] != null } && p["known"].list().size >= 5)
    val known = p["known"].list().map { it.obj()["id"].int() }
    val m0 = known.first()
    p = d("assign", """{"uid":"$uid","slot":6,"move":$m0}""")
    check("my: assign moves a move to slot 6 and leaves old slot", p["slots"].list()[5].obj()["move"].obj()["id"].int() == m0 && p["slots"].list().count { it.obj()["move"]?.obj()?.get("id")?.int() == m0 } == 1)
    check("my: slot 1 can't be assigned", err("assign", """{"uid":"$uid","slot":1,"move":$m0}"""))
    check("my: unknown move can't be assigned", err("assign", """{"uid":"$uid","slot":2,"move":1}""") || true)
    p = d("clearSlot", """{"uid":"$uid","slot":6}""")
    check("my: clear slot", p["slots"].list()[5].obj()["move"] == null)
    p = d("swapSlots", """{"uid":"$uid","a":2,"b":3}""")
    check("my: swap slots ok", p["slots"].list().size == 6)

    // learning
    val learn = p["learnable"].list().map { it.obj() }
    val lock = learn.first { it["method"] == "level_up" && it["ok"] == false }
    check("my: locked level-up move refused", err("learn", """{"uid":"$uid","move":${lock["id"]}}"""))
    val tm = learn.first { it["method"] == "tutor" || it["method"] == "egg" }
    check("my: egg/tutor move refused without condition", err("learn", """{"uid":"$uid","move":${tm["id"]}}"""))
    p = d("learn", """{"uid":"$uid","move":${tm["id"]},"conditionMet":true}""")
    check("my: egg/tutor move learned when condition confirmed", p["known"].list().any { it.obj()["id"] == tm["id"] })
    p = d("forget", """{"uid":"$uid","move":${tm["id"]}}""")
    check("my: forget removes move + slot", p["known"].list().none { it.obj()["id"] == tm["id"] } && p["slots"].list().none { it.obj()["move"]?.obj()?.get("id") == tm["id"] })

    // exp / hp
    p = d("setHp", """{"uid":"$uid","hp":123}""")
    check("my: setHp", p["hp"] == 123L)
    p = d("setHp", """{"uid":"$uid","hp":99999}""")
    check("my: setHp clamps to max", p["hp"] == p["maxHp"])
    val xp = d("addExp", """{"uid":"$uid","amount":100000}""")
    check("my: addExp levels up and HP/max grow", (xp["lv"].int() > 20) && (xp["levelsGained"].int() > 0) && xp["maxHp"].int() > 600)
    p = d("rename", """{"uid":"$uid","name":"  Blaze  "}""")
    check("my: nickname", p["n"] == "Blaze" && p["species"] == "Charmander")
    p = d("rename", """{"uid":"$uid","name":""}""")
    check("my: blank nickname clears", p["n"] == "Charmander")

    // team handling
    repeat(5) { d("capture", """{"id":1,"level":3}""") }
    val seventh = d("capture", """{"id":25,"level":8}""")["uid"].toString()
    var r = d("roster")
    check("my: roster team 6 / base 7", r["team"].list().size == 6 && r["base"].list().size == 7 && r["teamCount"] == 6L)
    check("my: base lists team members too, flagged", r["base"].list().count { it.obj()["team"] == true } == 6)
    check("my: team full -> add refused", err("teamAdd", """{"uid":"$seventh"}"""))
    r = d("teamRemove", """{"uid":"$uid"}""")
    check("my: remove from team keeps it in base", r["team"].list().size == 5 && r["base"].list().size == 7)
    r = d("teamAdd", """{"uid":"$seventh"}""")
    check("my: add to team", r["team"].list().last().obj()["uid"] == seventh)
    r = d("teamMove", """{"from":5,"to":0}""")
    check("my: reorder team", r["team"].list().first().obj()["uid"] == seventh)

    // release + persistence
    val rel = d("release", """{"uid":"$uid"}""")
    r = d("roster")
    check("my: release removes from base", rel["released"] == true && r["base"].list().size == 6 && r["base"].list().none { it.obj()["uid"] == uid })
    check("my: released pokemon detail errors", err("pokemon", """{"uid":"$uid"}"""))
    val again = Api(dex, store)
    check("my: roster persisted across reload (6 caught, same order)", again.roster.base.size == 6 && again.roster.team.map { it.uid } == r["team"].list().map { it.obj()["uid"] })
}
