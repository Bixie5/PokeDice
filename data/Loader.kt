package pokedice.data

import pokedice.core.*
import java.io.File

/** Reads the bundled Pokedex assets (species.json + moves.json, made by tools/build_pokedex.py). */
object PokedexLoader {
    private val METHODS = LearnMethod.values()          // order matches the builder: level-up, egg, tutor, machine
    private val STAT_KEYS = listOf("hp", "attack", "defense", "special-attack", "special-defense", "speed")

    fun load(speciesJson: String, movesJson: String): Pokedex {
        val moves = Json.parse(movesJson).list().map { parseMove(it.obj()) }.associateBy { it.id }
        val species = Json.parse(speciesJson).list().map { parseSpecies(it.obj()) }
        return Pokedex(species, moves)
    }

    fun loadDir(dir: File): Pokedex =
        load(File(dir, "species.json").readText(Charsets.UTF_8), File(dir, "moves.json").readText(Charsets.UTF_8))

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
