package pokedice.data

import pokedice.core.*

/**
 * The single entry point the UI talks to: call(method, jsonArgs) -> jsonResult.
 * The Android app wires this to a WebView JavaScript bridge; the desktop preview wires it to HTTP.
 * Either way the screens run on exactly this logic.
 *
 * Every reply is {"ok":true,"data":...} or {"ok":false,"error":"..."}.
 */
class Api(private val dex: Pokedex, private val store: Store, teamSize: Int = 6) {

    /** Where the roster is saved (a file on the phone). */
    interface Store {
        fun load(): String?
        fun save(text: String)
    }

    val roster: Roster = store.load()?.let { runCatching { Roster.fromJson(it, teamSize) }.getOrNull() } ?: Roster(teamSize)

    private val children: Map<Int?, List<Species>> = dex.species.groupBy { it.evolvesFromId }

    fun call(method: String, args: String = "{}"): String = try {
        val a = if (args.isBlank()) emptyMap() else Json.parse(args).obj()
        Json.write(mapOf("ok" to true, "data" to dispatch(method, a)))
    } catch (e: Exception) {
        Json.write(mapOf("ok" to false, "error" to (e.message ?: e.toString())))
    }

    private fun dispatch(method: String, a: Map<String, Any?>): Any? = when (method) {
        "meta" -> meta()
        "search" -> search(a)
        "species" -> speciesDetail(dex.species(a["id"].int()) ?: error("Unknown Pokemon ${a["id"]}"))
        "move" -> moveDetail(dex.move(a["id"].int()) ?: error("Unknown move ${a["id"]}"))
        "capture" -> capture(a)
        "setCaptureLevel" -> { roster.setCaptureLevel(a["level"].int()); save(); roster.captureLevel }
        else -> error("Unknown method '$method'")
    }

    private fun save() = store.save(roster.toJson())

    // ---------------------------------------------------------------- meta + search

    private fun meta() = mapOf(
        "species" to dex.species.size, "moves" to dex.moves.size,
        "generations" to dex.species.map { it.generation }.distinct().sorted(),
        "types" to PType.values().map { it.name.lowercase() },
        "captureLevel" to roster.captureLevel, "teamSize" to roster.teamSize, "teamCount" to roster.team.size,
        "caught" to roster.base.size,
    )

    private fun search(a: Map<String, Any?>): Any {
        val filter = Pokedex.Filter(
            generations = (a["gens"] as List<*>?).orEmpty().map { it.int() }.toSet(),
            types = (a["types"] as List<*>?).orEmpty().map { PType.parse(it.str()) }.toSet(),
            allTypes = a["allTypes"] == true,
            rarity = (a["rarity"] as List<*>?).orEmpty().map { Pokedex.Rarity.valueOf(it.str().uppercase()) }.toSet(),
            query = (a["q"] as String?).orEmpty(),
        )
        val sort = (a["sort"] as String?)?.let { Pokedex.SortKey.valueOf(it.uppercase()) } ?: Pokedex.SortKey.NUMBER
        val found = dex.search(filter, sort, a["desc"] == true)
        return mapOf("total" to found.size, "items" to found.map {
            mapOf("id" to it.id, "n" to it.displayName, "t" to it.types.map { t -> t.name.lowercase() }, "g" to it.generation,
                "lg" to it.legendary, "my" to it.mythical)
        })
    }

    // ---------------------------------------------------------------- details

    private fun speciesDetail(s: Species): Map<String, Any?> {
        val statNames = listOf("HP" to "hp", "Attack" to "attack", "Defense" to "defense",
            "Sp. Atk" to "special-attack", "Sp. Def" to "special-defense", "Speed" to "speed")
        fun brief(e: LearnEntry): Map<String, Any?>? = dex.move(e.moveId)?.let { m ->
            mapOf("id" to m.id, "n" to m.displayName, "t" to m.type.name.lowercase(), "c" to m.category.name.lowercase(),
                "pw" to m.power, "ac" to m.accuracy, "lv" to e.level)
        }
        fun group(method: LearnMethod) = s.learnset.filter { it.method == method }.mapNotNull { brief(it) }
            .sortedWith(compareBy({ it["lv"] as Int }, { it["n"] as String }))
        return mapOf(
            "id" to s.id, "n" to s.displayName, "g" to s.generation, "t" to s.types.map { it.name.lowercase() },
            "lg" to s.legendary, "my" to s.mythical, "bb" to s.baby,
            "genus" to s.genus, "summary" to s.summary,
            "heightM" to s.heightDm / 10.0, "weightKg" to s.weightHg / 10.0,
            "abilities" to s.abilities,
            "stats" to statNames.map { (label, key) -> mapOf("k" to label, "v" to (s.baseStats[key] ?: 0)) },
            "total" to s.baseStatTotal,
            "evolution" to evolution(s),
            "defenses" to PType.values().associate { atk -> atk.name.lowercase() to TypeChart.against(atk, s.types) },
            "moves" to mapOf(
                "levelUp" to group(LearnMethod.LEVEL_UP), "machine" to group(LearnMethod.MACHINE),
                "egg" to group(LearnMethod.EGG), "tutor" to group(LearnMethod.TUTOR),
            ),
        )
    }

    /** The whole evolution family as a flat list; each node says which node it evolves from. */
    private fun evolution(s: Species): Map<String, Any?> {
        var root = s
        while (root.evolvesFromId != null) root = dex.species(root.evolvesFromId!!) ?: break
        val nodes = mutableListOf<Map<String, Any?>>()
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            nodes += mapOf("id" to cur.id, "n" to cur.displayName, "t" to cur.types.map { it.name.lowercase() }, "from" to cur.evolvesFromId)
            queue.addAll(children[cur.id].orEmpty())
        }
        return mapOf("current" to s.id, "nodes" to nodes)
    }

    private fun moveDetail(m: MoveData): Map<String, Any?> = mapOf(
        "id" to m.id, "n" to m.displayName, "t" to m.type.name.lowercase(), "c" to m.category.name.lowercase(),
        "pw" to m.power, "ac" to m.accuracy, "pp" to m.pp, "pr" to m.priority, "summary" to m.summary,
        "game" to describeInGame(m),
    )

    /** Plain-English lines explaining what the move does under this game's rules. */
    fun describeInGame(m: MoveData): List<String> {
        val spec = m.toSpec()
        val lines = mutableListOf<String>()
        lines += if (m.category == Category.STATUS) "Deals no damage; its attack value is 0 in any slot."
        else "Attack strength comes from the slot it sits in (2=20, 3=50, 4=100, 5=150, 6=200)."
        for (e in spec.effects) {
            val pct = e.chance ?: spec.accuracy
            val chance = if (pct >= 100) "" else " ($pct% chance)"
            lines += when (e) {
                is Effect.Inflict -> "Can leave the target ${e.status.label}$chance." +
                    if (e.chance == null) " The chance equals the move's accuracy." else ""
                is Effect.Confuse -> "Can confuse the target$chance."
                is Effect.StageChange -> {
                    val who = if (e.onSelf) "the user's" else "the target's"
                    val what = when (e.stat) { Stat.ATK -> "attack"; Stat.DEF -> "defense"; Stat.SPD -> "speed" }
                    val verb = if (e.delta > 0) "Raises" else "Lowers"
                    "$verb $who $what by ${kotlin.math.abs(e.delta)} stage(s)$chance."
                }
                is Effect.HealPercent -> "Heals the user for ${e.percent}% of its max HP."
                is Effect.Heal -> "Heals the user for ${e.amount} HP."
                is Effect.Recoil -> "The user takes ${e.amount} recoil damage."
            }
        }
        if (m.category != Category.STATUS && spec.effects.isNotEmpty()) lines += "Side effects only trigger if the attack lands."
        return lines
    }

    // ---------------------------------------------------------------- capture

    private fun capture(a: Map<String, Any?>): Any {
        val s = dex.species(a["id"].int()) ?: error("Unknown Pokemon ${a["id"]}")
        val r = roster.capture(dex, s.id, a["level"].intOrNull())
        save()
        return mapOf(
            "uid" to r.pokemon.uid, "name" to s.displayName, "level" to r.pokemon.level, "toTeam" to r.toTeam,
            "teamCount" to roster.team.size, "teamSize" to roster.teamSize, "caught" to roster.base.size,
            "captureLevel" to roster.captureLevel,
        )
    }
}
