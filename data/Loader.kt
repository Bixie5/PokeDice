package pokedice.data

import pokedice.core.*
import java.io.File

/** Reads the bundled Pokedex assets (species.json + moves.json, made by tools/build_pokedex.py). */
object PokedexLoader {
    private val METHODS = LearnMethod.values()          // order matches the builder: level-up, egg, tutor, machine
    private val STAT_KEYS = listOf("hp", "attack", "defense", "special-attack", "special-defense", "speed")

    /**
     * [levelsJson] = movelevels.json (tools/build_movelevels.py): replaces every Pokemon's learnset with its own
     * table of 20 moves, each with the level it unlocks at (4 at level 1, then every 5 levels to 60, then 70-100).
     */
    fun load(speciesJson: String, movesJson: String, formsJson: String? = null, levelsJson: String? = null): Pokedex {
        val dex = loadRaw(speciesJson, movesJson, formsJson)
        return if (levelsJson == null) dex else applyLevels(dex, levelsJson)
    }

    /** TM moves can be learned by every Pokemon that has them from this level on. */
    const val TM_LEVEL = 40

    private fun applyLevels(dex: Pokedex, levelsJson: String): Pokedex {
        val root = Json.parse(levelsJson).obj()
        val tables = root["t"].obj().mapValues { (_, v) -> v.list().map { it.list() }.map { LearnEntry(it[0].int(), LearnMethod.LEVEL_UP, it[1].int()) } }
        val same = root["same"].obj().mapKeys { it.key.toInt() }.mapValues { it.value.int() }
        val evo = root["evo"]?.obj().orEmpty().mapKeys { it.key.toInt() }.mapValues { it.value.int() }
        // species' own table (20 level-up moves) + all its TM moves (from TM_LEVEL) + egg/tutor moves (need a condition)
        // Dragon Ascent (Rayquaza's Mega move) can only ever be learned from its TM
        val dragonAscent = dex.moves.values.firstOrNull { it.name == "dragon-ascent" }?.id
        fun learnset(s: Species, rawTable: List<LearnEntry>): List<LearnEntry> {
            val table = rawTable.filter { it.moveId != dragonAscent }
            val inTable = table.map { it.moveId }.toSet()
            val extra = s.learnset.filter { it.moveId !in inTable && (it.method != LearnMethod.LEVEL_UP || it.moveId == dragonAscent) && it.method != LearnMethod.OTHER }
                .groupBy { it.moveId }.map { (_, es) ->
                    val e = es.firstOrNull { it.method == LearnMethod.MACHINE } ?: es.first()
                    val machine = e.method == LearnMethod.MACHINE || e.moveId == dragonAscent
                    LearnEntry(e.moveId, if (machine) LearnMethod.MACHINE else e.method, if (machine) TM_LEVEL else 1)
                }
            return table + extra
        }
        val rebuilt = HashMap<Int, List<LearnEntry>>()
        fun fix(s: Species): Species {
            val key = if (tables.containsKey(s.id.toString())) s.id else (same[s.id] ?: s.speciesId)
            val own = tables[key.toString()] ?: return s.copy(evolvesAtLevel = evo[s.id])
            val src = if (key == s.id) s else (dex.species(key) ?: s)
            val ls = rebuilt.getOrPut(key) { learnset(src, own) }
            return s.copy(learnset = ls, evolvesAtLevel = evo[s.id])
        }
        return Pokedex(dex.species.map(::fix), dex.moves, dex.forms.map(::fix), dex.cosmetics.map(::fix), dex.patterns)
    }

    fun loadQuest(json: String?): QuestData = QuestData.parse(json)

    fun loadShop(itemsJson: String?, evoJson: String?): Shop = if (itemsJson == null) Shop.EMPTY else Shop.parse(itemsJson, evoJson)

    private fun loadRaw(speciesJson: String, movesJson: String, formsJson: String?): Pokedex {
        val moves = Json.parse(movesJson).list().map { parseMove(it.obj()) }.associateBy { it.id }
        val species = Json.parse(speciesJson).list().map { parseSpecies(it.obj()) }
        if (formsJson == null) return Pokedex(species, moves)
        val base = species.associateBy { it.id }
        val root = Json.parse(formsJson).obj()
        val forms = root["forms"].list().mapNotNull { parseForm(it.obj(), base, false) }
        val cosmetics = root["cosmetic"].list().mapNotNull { parseForm(it.obj(), base, true) }
        val patterns = root["patterns"].list().map { it.obj() }.map { o ->
            Pattern(o["sp"].int(), (o["fid"] as String?).orEmpty(), o["cn"].str(), o["df"] != null, artFlags(o))
        }
        return Pokedex(species, moves, forms, cosmetics, patterns)
    }

    /** [withLevels] applies movelevels.json (the real game rules); off, the PokeAPI learnsets are used as they are. */
    fun loadDir(dir: File, withLevels: Boolean = false): Pokedex {
        val forms = File(dir, "forms.json").takeIf { it.exists() }?.readText(Charsets.UTF_8)
        val levels = if (withLevels) File(dir, "movelevels.json").takeIf { it.exists() }?.readText(Charsets.UTF_8) else null
        return load(File(dir, "species.json").readText(Charsets.UTF_8), File(dir, "moves.json").readText(Charsets.UTF_8), forms, levels)
    }

    private fun artFlags(o: Map<String, Any?>) = (if (o["ha"] != null) 1 else 0) or (if (o["oa"] != null) 2 else 0) or (if (o["sa"] != null) 4 else 0)

    private fun parseForm(o: Map<String, Any?>, base: Map<Int, Species>, cosmetic: Boolean): Species? {
        val b = base[o["sp"].int()] ?: return null
        val st = o["st"].list().map { it.int() }
        val learn = if (o["ls"] != null) o["ls"].list().map { it.int() }.chunked(3).map { (m, c, l) -> LearnEntry(m, METHODS[c], l) } else b.learnset
        return Species(
            id = o["id"].int(), name = o["n"].str(), label = o["dn"].str(),
            generation = o["g"].intOrNull() ?: b.generation, types = o["t"].list().map { PType.parse(it.str()) },
            legendary = b.legendary, mythical = b.mythical, baby = false, genus = b.genus, summary = b.summary,
            heightDm = o["h"].int(), weightHg = o["w"].int(), baseStats = STAT_KEYS.zip(st).toMap(),
            abilities = o["ab"].list().map { it.str() }, evolvesFromId = null, learnset = learn,
            speciesId = b.id, formKind = if (cosmetic) "cosmetic" else o["k"].str(),
            region = (o["r"] as String?).orEmpty(), battleOnly = o["bo"] != null, artFlags = artFlags(o),
            cosmeticName = if (cosmetic) (o["cn"] as String?).orEmpty() else "",
        )
    }

    private fun parseSpecies(o: Map<String, Any?>): Species {
        val st = o["st"].list().map { it.int() }
        val ls = o["ls"].list().map { it.int() }.chunked(3).map { (move, code, level) -> LearnEntry(move, METHODS[code], level) }
        return Species(
            id = o["id"].int(), name = o["n"].str(), label = (o["dn"] as String?).orEmpty(),
            generation = o["g"].int(), types = o["t"].list().map { PType.parse(it.str()) },
            legendary = o["lg"] != null, mythical = o["my"] != null, baby = o["bb"] != null,
            genus = (o["gn"] as String?).orEmpty(), summary = (o["s"] as String?).orEmpty(),
            heightDm = o["h"].int(), weightHg = o["w"].int(),
            baseStats = STAT_KEYS.zip(st).toMap(),
            abilities = o["ab"].list().map { it.str() },
            evolvesFromId = o["ev"].intOrNull(), learnset = ls,
        )
    }

    private fun parseMove(o: Map<String, Any?>) = MoveData(
        id = o["id"].int(), name = o["n"].str(), label = (o["dn"] as String?).orEmpty(),
        type = PType.parse(o["t"].str()),
        category = when (o["c"].str()) { "p" -> Category.PHYSICAL; "s" -> Category.SPECIAL; else -> Category.STATUS },
        power = o["pw"].intOrNull(), accuracy = o["ac"].intOrNull(), pp = o["pp"].intOrNull(),
        priority = o["pr"].intOrNull() ?: 0, summary = (o["tx"] as String?).orEmpty(),
        ailment = o["al"] as String?, ailmentChance = o["alc"].intOrNull() ?: 0,
        statChanges = (o["sc"] as List<*>?).orEmpty().map { StatChange(Stat.valueOf(it.list()[0].str()), it.list()[1].int()) },
        statChance = o["scc"].intOrNull() ?: 0, targetsUser = o["tu"] != null,
        healingPercent = o["hl"].intOrNull() ?: 0,
    )
}

/**
 * Sprite image addresses (PokeAPI's public sprite repo on GitHub). Every function returns candidates in
 * the order the app should try them: animated first, static as the fallback. The app downloads the first
 * one that exists and caches it on the phone.
 */
object Sprites {
    private const val BASE = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon"
    private const val GEN5 = "$BASE/versions/generation-v/black-white/animated"

    fun artwork(id: Int) = "$BASE/other/official-artwork/$id.png"
    fun home(id: Int) = "$BASE/other/home/$id.png"

    /** Front view, for the Pokedex and for the opponent in battle. */
    fun front(id: Int): List<String> = listOf("$BASE/other/showdown/$id.gif", "$GEN5/$id.gif", "$BASE/$id.png")

    /** Back view (facing away), for your own Pokemon in battle. The app can mirror a front sprite as the last resort. */
    fun back(id: Int): List<String> =
        listOf("$BASE/other/showdown/back/$id.gif", "$GEN5/back/$id.gif", "$BASE/back/$id.png")

    /** Still image for lists and grids. */
    fun still(id: Int): List<String> = listOf("$BASE/$id.png", artwork(id))
}
