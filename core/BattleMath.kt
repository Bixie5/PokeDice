package pokedice.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

object BattleMath {
    const val BASE_HP = 400   // HP at level 1
    /** Legendary, mythical and Ultra Beast Pokemon: same curve, starting at 600 (L10=700 ... L100=1600). */
    const val LEGENDARY_BASE_HP = 600
    /** Mega Evolution, Primal Reversion, Gigantamax and other form changes add this to max HP. */
    const val FORM_HP_BONUS = 100
    const val MAX_LEVEL = 100

    /**
     * Max HP by level: 400 at L1, +10 per level, plus one extra +10 once level >= 10,
     * so every 10th level is a round hundred (L10=500, L20=600 ... L100=1400).
     */
    fun maxHpForLevel(level: Int, bigHp: Boolean = false): Int {
        val l = level.coerceIn(1, MAX_LEVEL)
        return (if (bigHp) LEGENDARY_BASE_HP else BASE_HP) + 10 * (l - 1) + if (l >= 10) 10 else 0
    }

    /** Slot 1..6 -> base attack strength. Slot 1 is always 0 (the "nil" slot). */
    val SLOT_VALUES = intArrayOf(0, 20, 50, 100, 150, 200)

    fun slotValue(slot: Int): Int = SLOT_VALUES[slot - 1]

    /**
     * A move's attack value after type effectiveness + STAB.
     * Slot 1 (0) stays 0 no matter what. Everything else is scaled, then rounded.
     * Example: slot 4 (100) fire move vs grass = 100 * 1.25 = 125.
     */
    fun effectiveAttack(
        slot: Int,
        moveType: PType,
        attackerTypes: List<PType>,
        defenderTypes: List<PType>,
        extraMultiplier: Double = 1.0, // status effects, scary face, etc. plug in here later
    ): Int {
        val base = slotValue(slot)
        if (base == 0) return 0
        val mult = TypeChart.moveMultiplier(moveType, attackerTypes, defenderTypes) * extraMultiplier
        return (base * mult).roundToInt().coerceAtLeast(0)
    }

    /** Result of one clash between two effective attack values. */
    data class Clash(val damageToA: Int, val damageToB: Int)

    /**
     * Your rule: damage = |A - B|, dealt to whoever attacked with the LOWER value.
     * Equal values -> nobody takes damage.
     */
    fun resolveClash(attackA: Int, attackB: Int): Clash {
        val diff = abs(attackA - attackB)
        return when {
            attackA < attackB -> Clash(damageToA = diff, damageToB = 0)
            attackB < attackA -> Clash(damageToA = 0, damageToB = diff)
            else -> Clash(0, 0)
        }
    }

    // ---------------- EXP ----------------

    /** EXP needed to go from [level] to level+1: 120 * level^1.3 */
    fun expToNext(level: Int): Int = (120.0 * level.toDouble().pow(1.3)).roundToInt()

    /** Base EXP for a same-level win: 25 + 15 * enemyLevel */
    fun baseExp(enemyLevel: Int): Int = 25 + 15 * enemyLevel

    /**
     * EXP gained for a win. Adjusted by 15% per level the enemy is above (+) or below (-) you,
     * then multiplied by perks. Floored at 10% so very low-level wins still give something.
     */
    fun expGain(myLevel: Int, enemyLevel: Int, perkMultiplier: Double = 1.0): Int {
        val diff = enemyLevel - myLevel
        val levelAdj = max(0.10, 1.0 + 0.15 * diff)
        return (baseExp(enemyLevel) * levelAdj * perkMultiplier).roundToInt().coerceAtLeast(1)
    }

    /** Adds EXP and applies any level-ups. Returns (newLevel, newExp, levelsGained). */
    fun applyExp(level: Int, exp: Int, gained: Int): Triple<Int, Int, Int> {
        var lv = level
        var e = exp + gained
        var up = 0
        while (lv < MAX_LEVEL && e >= expToNext(lv)) {
            e -= expToNext(lv)
            lv++
            up++
        }
        if (lv >= MAX_LEVEL) e = 0
        return Triple(lv, e, up)
    }
}
