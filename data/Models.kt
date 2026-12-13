package pokedice.data

import pokedice.core.*

enum class LearnMethod { LEVEL_UP, EGG, TUTOR, MACHINE, OTHER }

/**
 * One way a species can learn a move. For LEVEL_UP, [level] is the level it is learned at.
 * Other methods are "conditions" (a TM, a tutor, breeding...) the player has to unlock.
 */
data class LearnEntry(val moveId: Int, val method: LearnMethod, val level: Int = 0)

data class Species(
    val id: Int,
    val name: String,
    val generation: Int,
    val types: List<PType>,
    val legendary: Boolean = false,
    val mythical: Boolean = false,
    val baby: Boolean = false,
    val genus: String = "",
    val summary: String = "",
    val heightDm: Int = 0,
    val weightHg: Int = 0,
    val baseStats: Map<String, Int> = emptyMap(),
    val abilities: List<String> = emptyList(),
    val evolvesFromId: Int? = null,
    /** Level at which its pre-evolution turns into it (Charizard 36), or null for stone/trade/friendship evolutions. */
    val evolvesAtLevel: Int? = null,
    val learnset: List<LearnEntry> = emptyList(),
    /** Official English name ("Mr. Mime"); empty = derive from [name]. */
    val label: String = "",
    /** Dex number of the species this entry belongs to (forms keep their own PokeAPI id in [id]). */
    val speciesId: Int = id,
    /** "" for a normal species; otherwise mega, primal, gmax, regional, other, or cosmetic. */
    val formKind: String = "",
    val region: String = "",
    val battleOnly: Boolean = false,
    /** Which artwork exists for this id: 1 = HOME render, 2 = official artwork, 4 = plain sprite. */
    val artFlags: Int = 0,
    /** For cosmetic forms: the label shown on the About page. */
    val cosmeticName: String = "",
) {
    val isForm: Boolean get() = formKind.isNotEmpty()
    /** Legendary and mythical Pokemon are treated alike by the battle rules. */
    val isLegendary: Boolean get() = legendary || mythical
    val baseStatTotal: Int get() = baseStats.values.sum()
    val displayName: String get() = label.ifEmpty { name.split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } }
}

data class StatChange(val stat: Stat, val delta: Int)

/** A move as shown in the Pokedex, plus the data needed to turn it into a battle MoveSpec. */
data class MoveData(
    val id: Int,
    val name: String,
    val type: PType,
    val category: Category,
    val power: Int? = null,
    val accuracy: Int? = null,
    val pp: Int? = null,
    val priority: Int = 0,
    val summary: String = "",
    /** PokeAPI ailment name: "paralysis", "sleep", "burn", "poison", "freeze", "confusion" are used by the engine. */
    val ailment: String? = null,
    val ailmentChance: Int = 0,
    val statChanges: List<StatChange> = emptyList(),
    val statChance: Int = 0,
    val targetsUser: Boolean = false,
    val healingPercent: Int = 0,
    /** Official English name ("Double-Edge"); empty = derive from [name]. */
    val label: String = "",
    /** Dex number of the species this entry belongs to (forms keep their own PokeAPI id in [id]). */
    val speciesId: Int = id,
    /** "" for a normal species; otherwise mega, primal, gmax, regional, other, or cosmetic. */
    val formKind: String = "",
    val region: String = "",
    val battleOnly: Boolean = false,
    /** Which artwork exists for this id: 1 = HOME render, 2 = official artwork, 4 = plain sprite. */
    val artFlags: Int = 0,
    /** For cosmetic forms: the label shown on the About page. */
    val cosmeticName: String = "",
) {
    val isForm: Boolean get() = formKind.isNotEmpty()
    val displayName: String get() = label.ifEmpty { name.split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } }

    /**
     * Converts to the engine's MoveSpec. Pure status moves use their accuracy as the infliction chance
     * (chance = null); damaging moves with a side effect use that effect's own chance.
     */
    fun toSpec(): MoveSpec {
        val isStatus = category == Category.STATUS
        val fx = mutableListOf<Effect>()

        val ailChance = if (isStatus || ailmentChance <= 0) null else ailmentChance
        when (ailment) {
            "paralysis" -> fx += Effect.Inflict(Status.PARALYSIS, ailChance)
            "sleep" -> fx += Effect.Inflict(Status.SLEEP, ailChance)
            "burn" -> fx += Effect.Inflict(Status.BURN, ailChance)
            "poison" -> fx += Effect.Inflict(Status.POISON, ailChance)
            "freeze" -> fx += Effect.Inflict(Status.FREEZE, ailChance)
            "confusion" -> fx += Effect.Confuse(ailChance)
        }
        for (sc in statChanges) {
            // Status moves follow their target; damaging moves buff the user and debuff the foe.
            val onSelf = if (isStatus) targetsUser else sc.delta > 0
            fx += Effect.StageChange(sc.stat, sc.delta, onSelf, if (statChance <= 0) 100 else statChance)
        }
        if (healingPercent > 0) fx += Effect.HealPercent(healingPercent)
        return MoveSpec(displayName, type, category, accuracy ?: 100, fx)
    }
}

/** A cosmetic variant that shares its Pokemon's id (Vivillon patterns, Unown letters, Alcremie flavours...). */
data class Pattern(val speciesId: Int, val formId: String, val name: String, val isDefault: Boolean, val artFlags: Int) {
    /** File name stem of its artwork in the sprite repo, e.g. "666-fancy". */
    val stem: String get() = if (isDefault || formId.isEmpty()) "$speciesId" else "$speciesId-$formId"
}
