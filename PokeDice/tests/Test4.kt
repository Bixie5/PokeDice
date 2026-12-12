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
