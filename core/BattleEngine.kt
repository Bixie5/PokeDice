package pokedice.core

import kotlin.math.abs

data class TurnResult(
    val attackA: Int,
    val attackB: Int,
    val damageToA: Int,
    val damageToB: Int,
    val log: List<String>,
)

/**
 * Resolves one simultaneous turn.
 * Pipeline: pre-move checks (sleep/freeze/paralysis/confusion) -> effective attacks -> clash damage
 *           -> fire thaw -> move effects -> end-of-turn damage and countdowns.
 */
object BattleEngine {

    /** SELF_THAW is a free action: the Pokemon thaws itself (and pays for it) but still acts this turn. */
    private enum class Act { GO, STOP, CONFUSED, SELF_THAW }

    fun resolveTurn(a: Combatant, ca: Choice, b: Combatant, cb: Choice, dice: Dice): TurnResult {
        val log = mutableListOf<String>()

        val aWasConfused = a.confusedTurns > 0
        val bWasConfused = b.confusedTurns > 0

        // 1. can each side act?
        val actA = preAct(a, ca, dice, log)
        val actB = preAct(b, cb, dice, log)
        val aActs = actA == Act.GO || actA == Act.SELF_THAW
        val bActs = actB == Act.GO || actB == Act.SELF_THAW

        // 2. self-inflicted harm: confusion hit or thawing yourself with your own fire move
        selfHarm(a, b, ca, actA, log)
        selfHarm(b, a, cb, actB, log)

        // 3. effective attack values
        val atkA = attackValue(a, b, ca, aActs)
        val atkB = attackValue(b, a, cb, bActs)
        if (aActs) log += "${a.name} used ${ca.move.name}!"
        if (bActs) log += "${b.name} used ${cb.move.name}!"
        effectivenessLine(ca, b, atkA, aActs)?.let { log += it }
        effectivenessLine(cb, a, atkB, bActs)?.let { log += it }

        // 4. clash. A Pokemon that just woke up can't deal damage, only soak it up.
        val clash = BattleMath.resolveClash(atkA, atkB)
        val dmgToA = if (b.drowsy) 0 else clash.damageToA
        val dmgToB = if (a.drowsy) 0 else clash.damageToB
        a.damage(dmgToA)
        b.damage(dmgToB)
        log += "Clash: $atkA vs $atkB"
        if (a.drowsy && clash.damageToB > 0) log += "${a.name} is still drowsy and can't hurt ${b.name}."
        if (b.drowsy && clash.damageToA > 0) log += "${b.name} is still drowsy and can't hurt ${a.name}."
        if (dmgToA > 0) log += "${a.name} took $dmgToA damage."
        if (dmgToB > 0) log += "${b.name} took $dmgToB damage."

        // 5. a fire move that connects thaws a frozen target
        fireThaw(a, b, ca, atkA, aActs, log)
        fireThaw(b, a, cb, atkB, bActs, log)

        // 6. move effects (a fainted Pokemon's move does nothing)
        if (!a.fainted && aActs) applyEffects(a, b, ca, atkA, atkB, dice, log)
        if (!b.fainted && bActs) applyEffects(b, a, cb, atkB, atkA, dice, log)

        // 7. end of turn
        endOfTurn(a, log)
        endOfTurn(b, log)
        if (aWasConfused && a.confusedTurns == 0 && !a.fainted) log += "${a.name} snapped out of confusion!"
        if (bWasConfused && b.confusedTurns == 0 && !b.fainted) log += "${b.name} snapped out of confusion!"
        if (a.fainted) log += "${a.name} fainted!"
        if (b.fainted) log += "${b.name} fainted!"

        return TurnResult(atkA, atkB, dmgToA, dmgToB, log)
    }

    // ------------------------------------------------------------ pre-move

    private fun preAct(p: Combatant, c: Choice, dice: Dice, log: MutableList<String>): Act {
        // A frozen Pokemon can thaw itself by turning a damaging fire move on itself.
        if (p.status == Status.FREEZE && c.move.type == PType.FIRE &&
            c.move.category != Category.STATUS && BattleMath.slotValue(c.slot) > 0) {
            p.cure()
            return Act.SELF_THAW
        }

        when (p.status) {
            Status.SLEEP -> {
                if (p.sleepTurns <= 0) {
                    wakeUp(p, log)
                } else if (p.sleepGuaranteed) {
                    p.sleepGuaranteed = false
                    p.sleepTurns--
                    log += "${p.name} is fast asleep."
                    return Act.STOP
                } else if (dice.roll(4) == 1) {
                    wakeUp(p, log)
                } else {
                    p.sleepTurns--
                    log += "${p.name} is fast asleep."
                    return Act.STOP
                }
            }
            Status.FREEZE -> {
                val thawed = when {
                    p.legendary -> dice.roll(10) <= 4
                    p.level <= StatMods.LOW_LEVEL_MAX -> dice.roll(10) <= 2
                    else -> dice.roll(6) <= 2
                }
                if (thawed) {
                    p.cure()
                    log += "${p.name} thawed out!"
                } else {
                    log += "${p.name} is frozen solid."
                    return Act.STOP
                }
            }
            Status.PARALYSIS -> {
                val free = if (p.level <= StatMods.LOW_LEVEL_MAX) dice.roll(4) == 1 else dice.roll(6) <= 2
                if (!free) {
                    log += "${p.name} is paralyzed and can't move!"
                    return Act.STOP
                }
                log += "${p.name} fights through the paralysis!"
            }
            else -> {}
        }

        if (p.confusedTurns > 0) {
            p.confusedTurns--   // this turn is one of its 2-3 confused turns: roll for the self-hit
            if (dice.roll(6) <= StatMods.CONFUSION_HIT_MAX) return Act.CONFUSED
        }
        return Act.GO
    }

    private fun wakeUp(p: Combatant, log: MutableList<String>) {
        p.cure()
        p.drowsy = true
        log += "${p.name} woke up! It can't deal damage this turn."
    }

    private fun selfHarm(p: Combatant, foe: Combatant, c: Choice, act: Act, log: MutableList<String>) {
        when (act) {
            Act.CONFUSED -> {
                val hurt = attackValue(p, foe, c, true) / 2
                p.damage(hurt)
                log += "${p.name} hurt itself in its confusion! (-$hurt)"
            }
            Act.SELF_THAW -> {
                val extra = StatMods.atkDef(p.stage(Stat.ATK)) * StatMods.spd(p.stage(Stat.SPD))
                val hurt = BattleMath.effectiveAttack(c.slot, c.move.type, p.types, p.types, extra) / 2
                p.damage(hurt)
                log += "${p.name} thawed itself with ${c.move.name}! (-$hurt) It can still act this turn."
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------ attack value

    private fun attackValue(user: Combatant, foe: Combatant, c: Choice, acts: Boolean): Int {
        if (!acts || c.move.category == Category.STATUS) return 0
        val extra = StatMods.atkDef(user.stage(Stat.ATK)) *
            StatMods.spd(user.stage(Stat.SPD)) /
            StatMods.atkDef(foe.stage(Stat.DEF)) *
            StatMods.statusAttack(user, c.move.category)
        return BattleMath.effectiveAttack(c.slot, c.move.type, user.types, foe.types, extra)
    }

    private fun effectivenessLine(c: Choice, foe: Combatant, atk: Int, acts: Boolean): String? {
        if (!acts || c.move.category == Category.STATUS || BattleMath.slotValue(c.slot) == 0) return null
        if (TypeChart.isImmune(c.move.type, foe.types)) return "It doesn't affect ${foe.name}..."
        val m = TypeChart.against(c.move.type, foe.types)
        return when {
            m > 1.0 -> "It's super effective!"
            m < 1.0 -> "It's not very effective..."
            else -> null
        }
    }

    private fun fireThaw(user: Combatant, foe: Combatant, c: Choice, atk: Int, acts: Boolean, log: MutableList<String>) {
        if (acts && foe.status == Status.FREEZE && c.move.type == PType.FIRE &&
            c.move.category != Category.STATUS && atk > 0) {
            foe.cure()
            log += "${foe.name} was thawed by ${c.move.name}!"
        }
    }

    // ------------------------------------------------------------ effects

    private fun applyEffects(user: Combatant, foe: Combatant, c: Choice, userAtk: Int, foeAtk: Int,
                             dice: Dice, log: MutableList<String>) {
        val m = c.move
        val landed = m.category == Category.STATUS ||
            (userAtk > 0 && userAtk >= foeAtk && !user.drowsy)
        if (!landed) return
        for (e in m.effects) {
            if (!Chance.roll(dice, e.chance ?: m.accuracy)) continue
            when (e) {
                is Effect.StageChange -> {
                    val target = if (e.onSelf) user else foe
                    if (target.fainted) continue
                    val moved = target.changeStage(e.stat, e.delta)
                    val dir = if (e.delta > 0) "rose" else "fell"
                    log += if (moved == 0) "${target.name}'s ${e.stat} won't go any ${if (e.delta > 0) "higher" else "lower"}!"
                    else "${target.name}'s ${e.stat} $dir by ${abs(moved)}!"
                }
                is Effect.Inflict -> {
                    if (foe.fainted) continue
                    when {
                        foe.status != null -> log += "${foe.name} is already ${foe.status!!.label}."
                        e.status.blockedBy(foe.types) -> log += "${foe.name} can't be ${e.status.label}!"
                        else -> {
                            foe.inflict(e.status, user.legendary, dice)
                            log += "${foe.name} is now ${e.status.label}!"
                        }
                    }
                }
                is Effect.Confuse -> {
                    if (foe.fainted || foe.confusedTurns > 0) continue
                    foe.confusedTurns = if (dice.roll(4) <= 2) 2 else 3   // d4: 1-2 -> 2 turns, 3-4 -> 3 turns
                    log += "${foe.name} became confused!"
                }
                is Effect.Heal -> { user.heal(e.amount); log += "${user.name} recovered HP!" }
                is Effect.HealPercent -> { user.heal(user.maxHp * e.percent / 100); log += "${user.name} recovered HP!" }
                is Effect.Recoil -> { user.damage(e.amount); log += "${user.name} was hurt by recoil! (-${e.amount})" }
            }
        }
    }

    // ------------------------------------------------------------ end of turn

    private fun endOfTurn(p: Combatant, log: MutableList<String>) {
        p.drowsy = false
        if (p.fainted) return
        when (p.status) {
            Status.BURN -> {
                val dmg = (p.maxHp / if (p.statusByLegendary) 8 else 16).coerceAtLeast(1)
                p.damage(dmg)
                log += "${p.name} is hurt by its burn. (-$dmg)"
            }
            Status.POISON -> {
                val dmg = if (p.statusByLegendary) {
                    p.poisonStack++
                    (p.maxHp * p.poisonStack / 16).coerceAtLeast(1)
                } else {
                    (p.maxHp / 8).coerceAtLeast(1)
                }
                p.damage(dmg)
                log += "${p.name} is hurt by poison. (-$dmg)"
            }
            else -> {}
        }
        if (p.tickParalysis()) log += "${p.name} is no longer paralyzed."
        p.statusFresh = false
    }
}
