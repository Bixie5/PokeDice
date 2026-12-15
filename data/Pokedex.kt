package pokedice.data

import pokedice.core.PType

/** Read-only Pokedex: every species and move, with the search / filter / sort the menu needs. */
class Pokedex(
    val species: List<Species>, val moves: Map<Int, MoveData>,
    /** Alternate forms with their own page (mega, regional...). [species] stays the plain 1..1025 list. */
    val forms: List<Species> = emptyList(),
    /** Cosmetic forms that have their own id (Pikachu caps...): reachable by id, shown on the About page. */
    val cosmetics: List<Species> = emptyList(),
    val patterns: List<Pattern> = emptyList(),
) {
    private val byId = (species + forms + cosmetics).associateBy { it.id }
    private val formsBySpecies = forms.groupBy { it.speciesId }
    private val cosmeticsBySpecies = cosmetics.groupBy { it.speciesId }
    private val patternsBySpecies = patterns.groupBy { it.speciesId }

    fun formsOf(speciesId: Int): List<Species> = formsBySpecies[speciesId].orEmpty()
    fun cosmeticsOf(speciesId: Int): List<Species> = cosmeticsBySpecies[speciesId].orEmpty()
    fun patternsOf(speciesId: Int): List<Pattern> = patternsBySpecies[speciesId].orEmpty()

    fun species(id: Int): Species? = byId[id]

    /** Legendary, mythical and Ultra Beast Pokemon (and their forms) use the bigger HP curve. */
    fun bigHp(id: Int): Boolean {
        val s = byId[id] ?: return false
        val base = byId[s.speciesId] ?: s
        return s.isLegendary || base.isLegendary || base.id in ULTRA_BEASTS
    }

    companion object {
        val ULTRA_BEASTS = setOf(793, 794, 795, 796, 797, 798, 799, 803, 804, 805, 806)
    }
    fun move(id: Int): MoveData? = moves[id]

    enum class Rarity { LEGENDARY, MYTHICAL }
    enum class SortKey { NUMBER, NAME, TYPE, STATS }

    /**
     * Empty sets mean "no restriction".
     * [types]: a Pokemon matches if it has ANY chosen type, or ALL of them when [allTypes] is true.
     * [rarity]: LEGENDARY and/or MYTHICAL; with both chosen, either one matches.
     * [query]: name substring (case-insensitive) or Pokedex number ("25", "#025").
     */
    data class Filter(
        val generations: Set<Int> = emptySet(),
        val types: Set<PType> = emptySet(),
        val allTypes: Boolean = false,
        val rarity: Set<Rarity> = emptySet(),
        val query: String = "",
        /** Also list alternate forms (after their base species). */
        val showForms: Boolean = false,
        /** With forms shown: only these kinds (mega, primal, gmax, regional, other). Empty = every kind. Non-empty hides plain species. */
        val formKinds: Set<String> = emptySet(),
    )

    fun search(filter: Filter = Filter(), sort: SortKey = SortKey.NUMBER, descending: Boolean = false): List<Species> {
        val q = filter.query.trim().lowercase().removePrefix("#")
        val qNum = q.toIntOrNull()
        val pool = when {
            filter.formKinds.isNotEmpty() -> forms.filter { it.formKind in filter.formKinds }
            filter.showForms -> species + forms
            else -> species
        }
        val out = pool.filter { s ->
            (filter.generations.isEmpty() || s.generation in filter.generations) &&
                (filter.types.isEmpty() ||
                    if (filter.allTypes) s.types.containsAll(filter.types) else s.types.any { it in filter.types }) &&
                (filter.rarity.isEmpty() ||
                    (Rarity.LEGENDARY in filter.rarity && s.legendary) || (Rarity.MYTHICAL in filter.rarity && s.mythical)) &&
                (q.isEmpty() || (qNum != null && s.speciesId == qNum) || s.name.lowercase().contains(q) ||
                    s.displayName.lowercase().contains(q))
        }
        val sorted = when (sort) {
            SortKey.NUMBER -> out.sortedWith(compareBy({ it.speciesId }, { it.id }))
            SortKey.NAME -> out.sortedWith(compareBy({ it.displayName }, { it.id }))
            SortKey.TYPE -> out.sortedWith(compareBy({ it.types.first() }, { it.id }))
            SortKey.STATS -> out.sortedWith(compareBy({ it.baseStatTotal }, { it.id }))
        }
        return if (descending) sorted.reversed() else sorted
    }

    /** Level-up moves a species knows at [level] (everything learned at or below it), in learning order. */
    fun levelUpMovesUpTo(speciesId: Int, level: Int): List<Int> =
        byId[speciesId]?.learnset.orEmpty()
            .filter { it.method == LearnMethod.LEVEL_UP && it.level <= level }
            .sortedBy { it.level }
            .map { it.moveId }
            .distinct()
}
