package pokedice.core

/** Physical and special are the two damaging classes; burn only weakens PHYSICAL. */
enum class Category { PHYSICAL, SPECIAL, STATUS }

/**
 * One thing a move does besides (or instead of) clash damage.
 * chance is a percent: null means "use the move's accuracy" (the rule for status infliction),
 * 100 means always. Rolled with Chance.roll (d10 for multiples of 10).
 */
sealed interface Effect {
    val chance: Int?

    /** Raise/lower a stat stage. onSelf=true for buffs like Swords Dance, false for debuffs like Scary Face. */
    data class StageChange(val stat: Stat, val delta: Int, val onSelf: Boolean, override val chance: Int? = 100) : Effect

    /** Inflict a major status on the foe (one at a time). */
    data class Inflict(val status: Status, override val chance: Int? = null) : Effect

    data class Confuse(override val chance: Int? = null) : Effect

    /** Heal the user by a flat amount of HP. */
    data class Heal(val amount: Int, override val chance: Int? = 100) : Effect

    /** Heal the user by a percentage of its max HP (Recover = 50). */
    data class HealPercent(val percent: Int, override val chance: Int? = 100) : Effect

    /** User takes flat recoil damage. */
    data class Recoil(val amount: Int, override val chance: Int? = 100) : Effect
}

/**
 * A move as the battle engine sees it.
 * STATUS moves always have attack value 0 (they deal no clash damage) wherever they are slotted.
 * DAMAGING move effects only trigger if the attack "landed": value > 0 and not lower than the foe's.
 * accuracy is 1..100 (moves that never miss use 100) and doubles as the status-infliction chance.
 */
data class MoveSpec(
    val name: String,
    val type: PType,
    val category: Category,
    val accuracy: Int = 100,
    val effects: List<Effect> = emptyList(),
)

/** A player's pick for the turn: which slot (1-6) and which move sits in it. */
data class Choice(val slot: Int, val move: MoveSpec)

/** A few examples so tests have something to use; the full move list comes from the data layer (PokeAPI). */
object SampleMoves {
    val SCARY_FACE = MoveSpec("Scary Face", PType.NORMAL, Category.STATUS, 100,
        listOf(Effect.StageChange(Stat.SPD, -2, onSelf = false)))
    val SWORDS_DANCE = MoveSpec("Swords Dance", PType.NORMAL, Category.STATUS, 100,
        listOf(Effect.StageChange(Stat.ATK, 2, onSelf = true)))
    val THUNDER_WAVE = MoveSpec("Thunder Wave", PType.ELECTRIC, Category.STATUS, 90,
        listOf(Effect.Inflict(Status.PARALYSIS)))
    val SPORE = MoveSpec("Spore", PType.GRASS, Category.STATUS, 100, listOf(Effect.Inflict(Status.SLEEP)))
    val HYPNOSIS = MoveSpec("Hypnosis", PType.PSYCHIC, Category.STATUS, 60, listOf(Effect.Inflict(Status.SLEEP)))
    val TOXIC = MoveSpec("Toxic", PType.POISON, Category.STATUS, 90, listOf(Effect.Inflict(Status.POISON)))
    val CONFUSE_RAY = MoveSpec("Confuse Ray", PType.GHOST, Category.STATUS, 100, listOf(Effect.Confuse()))
    val FLAMETHROWER = MoveSpec("Flamethrower", PType.FIRE, Category.SPECIAL, 100,
        listOf(Effect.Inflict(Status.BURN, chance = 10)))
    val FIRE_PUNCH = MoveSpec("Fire Punch", PType.FIRE, Category.PHYSICAL, 100,
        listOf(Effect.Inflict(Status.BURN, chance = 10)))
    val ICE_BEAM = MoveSpec("Ice Beam", PType.ICE, Category.SPECIAL, 100,
        listOf(Effect.Inflict(Status.FREEZE, chance = 10)))
    val TACKLE = MoveSpec("Tackle", PType.NORMAL, Category.PHYSICAL, 100)
    val RECOVER = MoveSpec("Recover", PType.NORMAL, Category.STATUS, 100, listOf(Effect.HealPercent(50)))
}
