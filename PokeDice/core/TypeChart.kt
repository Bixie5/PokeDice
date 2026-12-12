package pokedice.core

/** The 18 types, Gen 6+ chart. */
enum class PType { NORMAL, FIRE, WATER, ELECTRIC, GRASS, ICE, FIGHTING, POISON, GROUND,
    FLYING, PSYCHIC, BUG, ROCK, GHOST, DRAGON, DARK, STEEL, FAIRY;
    companion object { fun parse(s: String): PType = valueOf(s.trim().uppercase()) }
}

object TypeChart {
    private fun l(vararg t: PType) = t.toSet()
    private val N = PType.NORMAL; private val F = PType.FIRE; private val W = PType.WATER
    private val E = PType.ELECTRIC; private val G = PType.GRASS; private val I = PType.ICE
    private val Fi = PType.FIGHTING; private val Po = PType.POISON; private val Gr = PType.GROUND
    private val Fl = PType.FLYING; private val Ps = PType.PSYCHIC; private val B = PType.BUG
    private val R = PType.ROCK; private val Gh = PType.GHOST; private val D = PType.DRAGON
    private val Dk = PType.DARK; private val S = PType.STEEL; private val Fa = PType.FAIRY

    private class Row(val se: Set<PType>, val nve: Set<PType>, val imm: Set<PType> = emptySet())

    private val chart: Map<PType, Row> = mapOf(
        N to Row(l(), l(R, S), l(Gh)),
        F to Row(l(G, I, B, S), l(F, W, R, D)),
        W to Row(l(F, Gr, R), l(W, G, D)),
        E to Row(l(W, Fl), l(E, G, D), l(Gr)),
        G to Row(l(W, Gr, R), l(F, G, Po, Fl, B, D, S)),
        I to Row(l(G, Gr, Fl, D), l(F, W, I, S)),
        Fi to Row(l(N, I, R, Dk, S), l(Po, Fl, Ps, B, Fa), l(Gh)),
        Po to Row(l(G, Fa), l(Po, Gr, R, Gh), l(S)),
        Gr to Row(l(F, E, Po, R, S), l(G, B), l(Fl)),
        Fl to Row(l(G, Fi, B), l(E, R, S)),
        Ps to Row(l(Fi, Po), l(Ps, S), l(Dk)),
        B to Row(l(G, Ps, Dk), l(F, Fi, Po, Fl, Gh, S, Fa)),
        R to Row(l(F, I, Fl, B), l(Fi, Gr, S)),
        Gh to Row(l(Ps, Gh), l(Dk), l(N)),
        D to Row(l(D), l(S), l(Fa)),
        Dk to Row(l(Ps, Gh), l(Fi, Dk, Fa)),
        S to Row(l(I, R, Fa), l(F, W, E, S)),
        Fa to Row(l(Fi, D, Dk), l(F, Po, S)),
    )

    // ---- Tuning knobs: "meaningful but not too impactful" ----
    const val SUPER = 1.25    // super effective
    const val RESIST = 0.80   // not very effective
    const val IMMUNE = 0.0    // true immunity: the attack value becomes 0
    const val STAB = 1.10     // move type matches one of the attacker's own types
    const val MIN_MULT = 0.50 // clamp for dual-type stacking (does not apply to immunity)
    const val MAX_MULT = 1.50

    /** Multiplier of one attacking type vs one defending type. */
    fun single(atk: PType, def: PType): Double {
        val r = chart.getValue(atk)
        return when (def) {
            in r.imm -> IMMUNE
            in r.se -> SUPER
            in r.nve -> RESIST
            else -> 1.0
        }
    }

    /** True if any of the defender's types is immune to this attacking type. */
    fun isImmune(atk: PType, defTypes: List<PType>): Boolean =
        defTypes.any { it in chart.getValue(atk).imm }

    /** Multiplier vs a (possibly dual-typed) defender. Immunity wins over everything; otherwise clamped. */
    fun against(atk: PType, defTypes: List<PType>): Double {
        if (isImmune(atk, defTypes)) return 0.0
        return defTypes.fold(1.0) { acc, t -> acc * single(atk, t) }.coerceIn(MIN_MULT, MAX_MULT)
    }

    /** Final multiplier for a move: type effectiveness x STAB. */
    fun moveMultiplier(moveType: PType, attackerTypes: List<PType>, defenderTypes: List<PType>): Double {
        val stab = if (moveType in attackerTypes) STAB else 1.0
        return against(moveType, defenderTypes) * stab
    }
}
