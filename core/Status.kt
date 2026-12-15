package pokedice.core

import kotlin.random.Random

// ---------------------------------------------------------------- dice

/** Anything that can roll a die. Swap in a "manual entry" version later so players can use real dice. */
interface Dice {
    /** Returns 1..sides inclusive. */
    fun roll(sides: Int): Int
}

class RandomDice(private val rng: Random = Random.Default) : Dice {
    override fun roll(sides: Int): Int = rng.nextInt(1, sides + 1)
}

/** Percent-chance checks done with the die a real player would pick up. */
object Chance {
    /** d10 for multiples of 10, d20 for multiples of 5, otherwise d100. 100+ always succeeds, 0 never. */
    fun roll(dice: Dice, percent: Int): Boolean = when {
        percent >= 100 -> true
        percent <= 0 -> false
        percent % 10 == 0 -> dice.roll(10) <= percent / 10
        percent % 5 == 0 -> dice.roll(20) <= percent / 5
        else -> dice.roll(100) <= percent
    }
}

// ---------------------------------------------------------------- status + stats

enum class Status(val label: String) {
    SLEEP("asleep"), PARALYSIS("paralyzed"), BURN("burned"), POISON("poisoned"), FREEZE("frozen");

    /** Type-based status immunities (Gen 6+ style). */
    fun blockedBy(types: List<PType>): Boolean = when (this) {
        BURN -> PType.FIRE in types
        PARALYSIS -> PType.ELECTRIC in types
        POISON -> PType.POISON in types || PType.STEEL in types
        FREEZE -> PType.ICE in types
        SLEEP -> false
    }
}

/** ATK covers attack + special attack, DEF covers defense + special defense, SPD is speed. */
enum class Stat { ATK, DEF, SPD }

/** All status/stat tuning numbers in one place. */
object StatMods {
    const val STAGE_LIMIT = 3
    const val ATKDEF_PER_STAGE = 0.15
    const val SPD_PER_STAGE = 0.10

    /** Levels up to this count as "low level" for paralysis / freeze rules. */
    const val LOW_LEVEL_MAX = 30

    // paralysis
    const val PARA_MULT_LOW = 0.75
    const val PARA_MULT_HIGH = 0.60
    const val PARA_MULT_LEGENDARY = 0.50

    // burn
    const val BURN_PHYSICAL_MULT = 0.75

    // confusion
    const val CONFUSION_HIT_MAX = 2     // d6: rolling <= this = hurts itself (2/6)
    // confusion lasts 2-3 turns (d4: 1-2 -> 2, 3-4 -> 3), rolled in the engine

    /** +15% per stage up; down stages use the reciprocal so -3 and +3 are mirror images. */
    fun atkDef(stage: Int): Double =
        if (stage >= 0) 1.0 + ATKDEF_PER_STAGE * stage else 1.0 / (1.0 + ATKDEF_PER_STAGE * -stage)

    fun spd(stage: Int): Double = 1.0 + SPD_PER_STAGE * stage

    fun paralysisMult(p: Combatant): Double = when {
        p.legendary -> PARA_MULT_LEGENDARY
        p.level > LOW_LEVEL_MAX -> PARA_MULT_HIGH
        else -> PARA_MULT_LOW
    }

    /** Attack multiplier caused by the user's own status, for a move of this category. */
    fun statusAttack(p: Combatant, category: Category): Double = when (p.status) {
        Status.PARALYSIS -> paralysisMult(p)
        Status.BURN -> if (category == Category.PHYSICAL) BURN_PHYSICAL_MULT else 1.0
        else -> 1.0
    }
}

// ---------------------------------------------------------------- combatant

/**
 * A Pokemon's live battle state. Created fresh from a caught Pokemon at the start of a battle.
 * [legendary] covers legendary and mythical Pokemon.
 */
class Combatant(
    name: String,
    types: List<PType>,
    val level: Int,
    val legendary: Boolean = false,
    maxHp: Int = BattleMath.maxHpForLevel(level),
    hp: Int = maxHp,
) {
    var name: String = name; private set
    var types: List<PType> = types; private set
    var maxHp: Int = maxHp; private set
    var hp: Int = hp.coerceIn(0, maxHp); private set

    /** Mid-battle form change: new look and types, and [bonus] more max HP and current HP. */
    fun transform(newName: String, newTypes: List<PType>, bonus: Int) {
        name = newName; types = newTypes; maxHp += bonus
        if (hp > 0) hp = (hp + bonus).coerceAtMost(maxHp)
    }

    var status: Status? = null; private set
    /** Paralysis turns left (ignored when [statusPermanent]). */
    var statusTurns = 0; private set
    /** Paralysis from a legendary: never wears off by turns, only by an item. */
    var statusPermanent = false; private set
    /** Burn / poison inflicted by a legendary hit harder. */
    var statusByLegendary = false; private set
    /** Turns of sleep left before the Pokemon wakes for sure. */
    var sleepTurns = 0
    /** True right after falling asleep: the very next turn is missed with no wake-up roll. */
    var sleepGuaranteed = false
    /** Turn counter for the legendary poison ramp (1/16, 2/16, ...). */
    var poisonStack = 0
    /** Set on the turn a status lands so duration counters don't tick that same turn. */
    var statusFresh = false
    /** Just woke up: this turn it can only negate/reduce incoming damage, not deal any. */
    var drowsy = false
    var confusedTurns = 0

    private val stages = mutableMapOf(Stat.ATK to 0, Stat.DEF to 0, Stat.SPD to 0)

    val fainted: Boolean get() = hp <= 0
    fun stage(s: Stat): Int = stages.getValue(s)

    /** Returns how many stages actually changed (0 if already at the limit). */
    fun changeStage(s: Stat, delta: Int): Int {
        val old = stage(s)
        val new = (old + delta).coerceIn(-StatMods.STAGE_LIMIT, StatMods.STAGE_LIMIT)
        stages[s] = new
        return new - old
    }

    fun damage(amount: Int) { hp = (hp - amount).coerceAtLeast(0) }
    fun heal(amount: Int) { hp = (hp + amount).coerceAtMost(maxHp) }

    /** Puts a major status on this Pokemon. Rolls the durations (sleep d3, paralysis d4) with [dice]. */
    fun inflict(s: Status, byLegendary: Boolean, dice: Dice) {
        cure()
        status = s
        statusByLegendary = byLegendary
        statusFresh = true
        when (s) {
            Status.SLEEP -> { sleepTurns = dice.roll(3); sleepGuaranteed = true }
            Status.PARALYSIS -> { statusPermanent = byLegendary; statusTurns = if (dice.roll(4) <= 2) 2 else 3 }
            else -> {}
        }
    }

    /** Clears the major status (items, special moves, natural recovery). */
    fun cure() {
        status = null; statusTurns = 0; statusPermanent = false; statusByLegendary = false
        sleepTurns = 0; sleepGuaranteed = false; poisonStack = 0; statusFresh = false
    }

    /**
     * Switching out does NOT cure a status. It stops the legendary poison build-up (the ramp restarts
     * at 1/16 on return) and clears confusion. Poison/burn damage only ticks for the active Pokemon,
     * so a benched Pokemon loses no HP.
     */
    fun onSwitchOut() { poisonStack = 0; confusedTurns = 0 }

    /** Called by the engine once per turn end for paralysis countdown. */
    internal fun tickParalysis(): Boolean {
        if (status != Status.PARALYSIS || statusPermanent) return false
        if (statusFresh) return false
        statusTurns--
        if (statusTurns <= 0) { cure(); return true }
        return false
    }
}
