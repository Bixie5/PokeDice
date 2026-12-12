package pokedice.data

import pokedice.core.PType

/** Read-only Pokedex: every species and move, with the search / filter / sort the menu needs. */
class Pokedex(val species: List<Species>, val moves: Map<Int, MoveData>) {
    private val byId = species.associateBy { it.id }

    fun species(id: Int): Species? = byId[id]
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
    )

    fun search(filter: Filter = Filter(), sort: SortKey = SortKey.NUMBER, descending: Boolean = false): List<Species> {
        val q = filter.query.trim().lowercase().removePrefix("#")
        val qNum = q.toIntOrNull()
        val out = species.filter { s ->
            (filter.generations.isEmpty() || s.generation in filter.generations) &&
                (filter.types.isEmpty() ||
                    if (filter.allTypes) s.types.containsAll(filter.types) else s.types.any { it in filter.types }) &&
                (filter.rarity.isEmpty() ||
                    (Rarity.LEGENDARY in filter.rarity && s.legendary) || (Rarity.MYTHICAL in filter.rarity && s.mythical)) &&
                (q.isEmpty() || (qNum != null && s.id == qNum) || s.name.lowercase().contains(q) ||
                    s.displayName.lowercase().contains(q))
        }
        val sorted = when (sort) {
            SortKey.NUMBER -> out.sortedBy { it.id }
            SortKey.NAME -> out.sortedBy { it.name }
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
