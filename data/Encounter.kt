package pokedice.data

import kotlin.random.Random
import pokedice.core.BattleMath

/** Evolution stage (1 = base form) and chain length of every species, from [Species.evolvesFromId]. */
class EvolutionInfo(private val dex: Pokedex) {
    private val stageOf = HashMap<Int, Int>()
    private val rootOf = HashMap<Int, Int>()
    private val lengthOfRoot = HashMap<Int, Int>()

    init {
        for (s in dex.species) {
            var cur = s; var st = 1; val seen = HashSet<Int>()
            while (true) { val p = cur.evolvesFromId?.let { dex.species(it) } ?: break; if (!seen.add(p.id)) break; cur = p; st++ }
            stageOf[s.id] = st; rootOf[s.id] = cur.id
            lengthOfRoot.merge(cur.id, st, ::maxOf)
        }
        // Alternate forms sit at the same stage as the species they belong to.
        for (f in dex.forms + dex.cosmetics) {
            stageOf[f.id] = stageOf[f.speciesId] ?: 1; rootOf[f.id] = rootOf[f.speciesId] ?: f.speciesId
        }
    }

    fun stage(id: Int) = stageOf[id] ?: 1
    fun root(id: Int) = rootOf[id] ?: id
    /** Number of stages in this species' evolution line (Eevee's line is 2, Charmander's is 3). */
    fun length(id: Int) = lengthOfRoot[root(id)] ?: 1
    fun isBase(id: Int) = stage(id) == 1
    /** Any second-stage Pokemon, whatever the line looks like (Vaporeon and Charmeleon both count). */
    fun isSecond(id: Int) = stage(id) == 2
    fun isThird(id: Int) = stage(id) == 3
}

/** The "Random Pokemon picker": 20 numbered wild Pokemon and a d20 ladder to pick one to fight. */
class Encounter(val entries: List<Entry>, val nominated: List<Int>) {
    enum class Phase { START, CHOSEN, LOST, FOUGHT }
    data class Entry(val n: Int, val speciesId: Int, val level: Int, val source: String)

    var pos = 0; private set                 // 0 = no roll yet; otherwise the entry number the player is on
    var phase = Phase.START; private set
    var lastRoll = 0; private set
    var won = false; var captured = false
    val current: Entry? get() = entries.getOrNull(pos - 1)

    /** A d20 roll. From the start it picks entry [roll]; later it moves forward [roll] places, or loses the chance past 20. */
    fun roll(r: Int) {
        require(r in 1..SIZE) { "A d20 roll is 1-20." }
        check(phase == Phase.START || phase == Phase.CHOSEN) { "No rolling right now." }
        lastRoll = r
        val next = pos + r
        if (next > SIZE) { phase = Phase.LOST; return }
        pos = next; phase = Phase.CHOSEN
    }

    fun fought(won: Boolean) { check(phase == Phase.CHOSEN) { "No Pokemon is chosen." }; phase = Phase.FOUGHT; this.won = won }

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "entries" to entries.map { mapOf("n" to it.n, "id" to it.speciesId, "lv" to it.level, "src" to it.source) },
        "nominated" to nominated, "pos" to pos, "phase" to phase.name, "last" to lastRoll, "won" to won, "captured" to captured,
    )

    companion object {
        const val SIZE = 20
        const val MAX_NOMINATIONS = 6
        const val LEGENDARY_ODDS = 2000

        /** (number of tries, percent chance each) for second-stage Pokemon, from how many the player owns. */
        fun secondStageTrials(owned: Int): Pair<Int, Int> = when { owned >= 6 -> 3 to 60; owned in 3..5 -> 2 to 50; else -> 0 to 0 }
        /** Same for third-stage Pokemon. */
        fun thirdStageTrials(owned: Int): Pair<Int, Int> = when { owned >= 6 -> 2 to 50; owned in 3..5 -> 1 to 50; else -> 0 to 0 }

        fun fromJson(o: Map<String, Any?>): Encounter {
            val e = Encounter(o["entries"].list().map { it.obj().let { m -> Entry(m["n"].int(), m["id"].int(), m["lv"].int(), m["src"].str()) } },
                o["nominated"].list().map { it.int() })
            e.pos = o["pos"].int(); e.phase = Phase.valueOf(o["phase"].str()); e.lastRoll = o["last"].int()
            e.won = o["won"].bool(); e.captured = o["captured"].bool()
            return e
        }

        /** Megas, Primals, Gigantamax and other battle-only forms never show up as wild Pokemon. */
        fun canAppearWild(s: Species) = !s.isForm || (s.formKind in setOf("regional", "other") && !s.battleOnly)

        /** Why [id] can't be nominated, or null if it can (only base forms may be nominated). */
        fun nominationProblem(dex: Pokedex, info: EvolutionInfo, id: Int): String? {
            val s = dex.species(id) ?: return "Unknown Pokemon."
            if (s.isForm && !canAppearWild(s)) return "${s.displayName} is a battle-only form and never appears in the wild."
            if (info.isBase(id)) return null
            val base = dex.species(info.root(id))?.displayName ?: "its base form"
            return "${s.displayName} is an evolution of $base. Only base forms can be nominated."
        }

        fun generate(dex: Pokedex, info: EvolutionInfo, caught: List<CaughtPokemon>, team: List<CaughtPokemon>,
                     nominated: List<Int>, rng: Random = Random.Default): Encounter {
            require(nominated.size in 1..MAX_NOMINATIONS) { "Nominate between 1 and 6 Pokemon." }
            require(nominated.toSet().size == nominated.size) { "Each nominated Pokemon must be different." }
            nominated.forEach { nominationProblem(dex, info, it)?.let { m -> throw IllegalArgumentException(m) } }

            val maxLevel = (8 + (team.maxOfOrNull { it.level } ?: 0)).coerceAtMost(BattleMath.MAX_LEVEL)
            fun level() = rng.nextInt(1, maxLevel + 1)

            val wild = dex.species + dex.forms.filter { canAppearWild(it) }
            val regular = wild.filter { !it.isLegendary }
            val basePool = regular.filter { info.isBase(it.id) }
            val secondPool = regular.filter { info.isSecond(it.id) }
            val thirdPool = regular.filter { info.isThird(it.id) }
            val rarePool = wild.filter { it.isLegendary }

            val used = nominated.toMutableSet()
            fun pick(pool: List<Species>): Species? = pool.filter { it.id !in used }.randomOrNull(rng)?.also { used += it.id }

            val ownedSecond = caught.count { info.isSecond(it.speciesId) }
            val ownedThird = caught.count { info.isThird(it.speciesId) }
            val out = ArrayList<Pair<Int, String>>()     // species id + source
            nominated.forEach { out += it to "nominated" }
            val room = SIZE - nominated.size

            // second / third stage slots, by what the player owns (rules 3-6)
            val (n2, p2) = secondStageTrials(ownedSecond)
            val (n3, p3) = thirdStageTrials(ownedThird)
            repeat(n2) { if (out.size < SIZE && rng.nextInt(100) < p2) pick(secondPool)?.let { out += it.id to "second" } }
            repeat(n3) { if (out.size < SIZE && rng.nextInt(100) < p3) pick(thirdPool)?.let { out += it.id to "third" } }

            // everything else: base forms, each with a 1 in 2000 chance to be a legendary/mythical instead (rule 7)
            while (out.size < SIZE) {
                val rare = if (rng.nextInt(LEGENDARY_ODDS) == 0) pick(rarePool) else null
                if (rare != null) out += rare.id to "rare"
                else out += (pick(basePool) ?: error("Ran out of Pokemon to pick.")).id to "base"
            }
            check(room >= 0)
            val shuffled = out.shuffled(rng)
            return Encounter(shuffled.mapIndexed { i, (id, src) -> Entry(i + 1, id, level(), src) }, nominated)
        }
    }
}
