import pokedice.core.*

class Fixed(private vararg val v: Int) : Dice { var i = 0; override fun roll(sides: Int) = v[i++ % v.size].coerceAtMost(sides) }

/** Scripted dice: fails loudly if the engine rolls a die the test did not expect. */
class Seq(private vararg val v: Int) : Dice {
    var i = 0; val sides = mutableListOf<Int>()
    override fun roll(sides: Int): Int { this.sides += sides; val x = v[i++]; require(x in 1..sides) { "roll $x not valid on d$sides" }; return x }
    val used get() = i
}
fun mk(n: String, t: PType, lv: Int = 5, leg: Boolean = false) = Combatant(n, listOf(t), lv, leg)
val T = SampleMoves.TACKLE
fun turn(a: Combatant, sa: Int, ma: MoveSpec, b: Combatant, sb: Int, mb: MoveSpec, d: Dice) =
    BattleEngine.resolveTurn(a, Choice(sa, ma), b, Choice(sb, mb), d)
var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "PASS " else "FAIL ") + name); if (!ok) fails++ }

fun main() {
    // ---- types
    check("fire>grass 1.25", TypeChart.single(PType.FIRE, PType.GRASS) == 1.25)
    check("fire>water 0.8", TypeChart.single(PType.FIRE, PType.WATER) == 0.8)
    check("normal>ghost immune=0", TypeChart.against(PType.NORMAL, listOf(PType.GHOST)) == 0.0)
    check("electric>ground/flying immune (dual)", TypeChart.against(PType.ELECTRIC, listOf(PType.GROUND, PType.FLYING)) == 0.0)
    check("ground>flying immune", TypeChart.isImmune(PType.GROUND, listOf(PType.FLYING)))
    check("dual 4x clamps to 1.5", TypeChart.against(PType.ICE, listOf(PType.DRAGON, PType.FLYING)) == 1.5)
    check("effectiveAttack slot4 fire vs grass = 125", BattleMath.effectiveAttack(4, PType.FIRE, listOf(PType.NORMAL), listOf(PType.GRASS)) == 125)
    check("slot4 fire STAB vs grass = 138", BattleMath.effectiveAttack(4, PType.FIRE, listOf(PType.FIRE), listOf(PType.GRASS)) == 138)
    check("slot1 stays 0", BattleMath.effectiveAttack(1, PType.FIRE, listOf(PType.FIRE), listOf(PType.GRASS)) == 0)
    check("normal slot6 vs ghost = 0", BattleMath.effectiveAttack(6, PType.NORMAL, listOf(PType.NORMAL), listOf(PType.GHOST)) == 0)
    // ---- clash
    check("clash 150 v 100 -> B takes 50", BattleMath.resolveClash(150, 100).let { it.damageToB == 0 && it.damageToA == 0 }.not().let { BattleMath.resolveClash(150,100).damageToB == 50 })
    check("clash tie", BattleMath.resolveClash(100, 100).let { it.damageToA == 0 && it.damageToB == 0 })
    // ---- max HP by level
    check("HP L1=400", BattleMath.maxHpForLevel(1) == 400)
    check("HP L9=480", BattleMath.maxHpForLevel(9) == 480)
    check("HP L10=500", BattleMath.maxHpForLevel(10) == 500)
    check("HP L11=510", BattleMath.maxHpForLevel(11) == 510)
    check("every 10th level is round hundred", (10..100 step 10).all { BattleMath.maxHpForLevel(it) == 400 + it * 10 })
    check("HP L100=1400", BattleMath.maxHpForLevel(100) == 1400)
    check("Combatant uses level HP", Combatant("X", listOf(PType.NORMAL), 20).maxHp == 600)
    // ---- exp
    check("expToNext 1/10/50/99", listOf(1,10,50,99).map { BattleMath.expToNext(it) } == listOf(120, 2394, 19402, 47153))
    check("expGain same level 10 = 175", BattleMath.expGain(10, 10) == 175)
    check("expGain L10 beats L5 = 1.75x(25+75)", BattleMath.expGain(5, 10) == (175 * 1.75).let { Math.round(it).toInt() } || BattleMath.expGain(5,10)==Math.round(175*1.75).toInt())
    // ---- engine
    val charm = Combatant("Charmander", listOf(PType.FIRE), 5)
    val bulb = Combatant("Bulbasaur", listOf(PType.GRASS, PType.POISON), 5)
    val r = BattleEngine.resolveTurn(charm, Choice(4, SampleMoves.FLAMETHROWER), bulb, Choice(4, SampleMoves.TACKLE), Fixed(100))
    println(r.log.joinToString("\n  ", "  "))
    check("flamethrower vs grass/poison: A=138, B=100, bulb -38", r.attackA == 138 && r.attackB == 100 && r.damageToB == 38 && bulb.hp == 440 - 38)
    // scary face: -2 SPD => foe attack x0.8
    val p1 = Combatant("P1", listOf(PType.NORMAL), 5); val p2 = Combatant("P2", listOf(PType.NORMAL), 5)
    BattleEngine.resolveTurn(p1, Choice(2, SampleMoves.SCARY_FACE), p2, Choice(4, SampleMoves.TACKLE), Fixed(100))
    check("scary face drops p2 SPD by 2, p1 took 110 (STAB)", p2.stage(Stat.SPD) == -2 && p1.hp == 440 - 110)
    val r2 = BattleEngine.resolveTurn(p1, Choice(4, SampleMoves.TACKLE), p2, Choice(4, SampleMoves.TACKLE), Fixed(100))
    check("after scary face p2 attack 110*0.8=88, p1 110", r2.attackB == 88 && r2.attackA == 110)
    // sleep
    val s1 = Combatant("S1", listOf(PType.GRASS), 5); val s2 = Combatant("S2", listOf(PType.NORMAL), 5)
    BattleEngine.resolveTurn(s1, Choice(2, SampleMoves.SPORE), s2, Choice(3, SampleMoves.TACKLE), Fixed(2))
    check("spore: s2 asleep 2 turns", s2.status == Status.SLEEP && s2.sleepTurns == 2)
    val r3 = BattleEngine.resolveTurn(s1, Choice(4, SampleMoves.TACKLE), s2, Choice(6, SampleMoves.TACKLE), Fixed(6))
    check("sleeping s2 attacks 0, s2 takes 100", r3.attackB == 0 && s2.hp == 440 - 100)
    // paralysis immunity
    val pika = Combatant("Pika", listOf(PType.ELECTRIC), 5); val tw = Combatant("TW", listOf(PType.NORMAL), 5)
    BattleEngine.resolveTurn(tw, Choice(2, SampleMoves.THUNDER_WAVE), pika, Choice(2, SampleMoves.TACKLE), Fixed(1))
    check("electric immune to paralysis", pika.status == null)
    // burn tick
    val b1 = Combatant("B1", listOf(PType.NORMAL), 5); val b2 = Combatant("B2", listOf(PType.GRASS), 5)
    BattleEngine.resolveTurn(b1, Choice(3, SampleMoves.FLAMETHROWER.copy(type = PType.FIRE)), b2, Choice(3, SampleMoves.TACKLE), Fixed(1))
    check("burn chance hit (roll 1<=10) -> burned + 20 tick", b2.status == Status.BURN)

    // ================= Stage 2b: revised status rules =================
    // chance helper dice choice
    check("chance 30% uses d10", Seq(3).let { Chance.roll(it, 30) && it.sides == listOf(10) })
    check("chance 90% d10 fail on 10", Seq(10).let { !Chance.roll(it, 90) })
    check("chance 95% uses d20", Seq(19).let { Chance.roll(it, 95) && it.sides == listOf(20) })
    check("chance 100 no roll", Seq().let { Chance.roll(it, 100) && it.used == 0 })

    // --- paralysis: inflict (acc 90 -> d10, then d4 for duration)
    run {
        val a = mk("A", PType.NORMAL); val b = mk("B", PType.NORMAL)
        val d = Seq(9, 3)
        turn(a, 2, SampleMoves.THUNDER_WAVE, b, 2, T, d)
        check("para: d10=9 passes acc 90, d4=3 -> 3 turns", b.status == Status.PARALYSIS && b.statusTurns == 3 && d.sides == listOf(10, 4))
        // next turn: break-free d4 fails -> can't move; tick 3->2
        val r1 = turn(a, 2, T, b, 3, T, Seq(2))
        check("para: failed d4 -> B attack 0, turns left 2", r1.attackB == 0 && b.statusTurns == 2)
        // success on 1 -> acts at x0.75 (50*1.1? Tackle normal vs normal: 50 * 1.0 STAB 1.1 * .75 = 41)
        val r2 = turn(a, 2, T, b, 3, T, Seq(1))
        check("para: d4=1 breaks free for the turn, attack x0.75 = 41", r2.attackB == 41 && b.status == Status.PARALYSIS && b.statusTurns == 1)
        val r3 = turn(a, 2, T, b, 3, T, Seq(2))
        check("para: wears off after its turns", b.status == null && r3.log.any { it.contains("no longer paralyzed") })
    }
    run { // low-level d4 duration 1-2 -> 2 turns
        val b = mk("B", PType.NORMAL); b.inflict(Status.PARALYSIS, false, Seq(2))
        check("para: d4=2 -> 2 turns", b.statusTurns == 2)
    }
    run { // multipliers by level / legendary
        val lo = mk("lo", PType.NORMAL, 30); val hi = mk("hi", PType.NORMAL, 31); val lg = mk("lg", PType.NORMAL, 10, true)
        check("para mult .75/.6/.5", StatMods.paralysisMult(lo) == 0.75 && StatMods.paralysisMult(hi) == 0.6 && StatMods.paralysisMult(lg) == 0.5)
    }
    run { // L31+ breaks free on d6 <=2; legendary-inflicted is permanent
        val b = mk("B", PType.NORMAL, 40); val foe = mk("A", PType.NORMAL, 40, leg = true)
        b.inflict(Status.PARALYSIS, byLegendary = true, Seq(1))
        val d = Seq(3, 3, 3)
        repeat(3) { turn(foe, 2, T, b, 2, T, Seq(3)) }
        check("legendary para: still paralysed after many turns", b.status == Status.PARALYSIS && b.statusPermanent)
        val r = turn(foe, 2, T, b, 3, T, Seq(2))
        check("L40 breaks free on d6=2, attack x0.6 (50*1.1*.6=33)", r.attackB == 33)
        b.cure(); check("item cures permanent para", b.status == null)
    }

    // --- freeze
    run {
        val a = mk("A", PType.NORMAL); val b = mk("B", PType.NORMAL); b.inflict(Status.FREEZE, false, Seq())
        val r = turn(a, 2, T, b, 4, T, Seq(3))   // L5: d10 <=2 to thaw; 3 fails
        check("freeze L5: d10=3 fails -> can't move", r.attackB == 0 && b.status == Status.FREEZE)
        val r2 = turn(a, 2, T, b, 4, T, Seq(2))
        check("freeze L5: d10=2 thaws and acts", b.status == null && r2.attackB == 110)
        val hi = mk("H", PType.NORMAL, 40); hi.inflict(Status.FREEZE, false, Seq())
        val d = Seq(2); turn(a, 2, T, hi, 4, T, d)
        check("freeze L40 uses d6 (2 thaws)", d.sides == listOf(6) && hi.status == null)
        val lg = mk("L", PType.NORMAL, 50, true); lg.inflict(Status.FREEZE, false, Seq())
        val d2 = Seq(5); turn(a, 2, T, lg, 4, T, d2)
        check("freeze legendary d10 <=4 thaws; 5 fails", d2.sides == listOf(10) && lg.status == Status.FREEZE)
        val d3 = Seq(4); turn(a, 2, T, lg, 4, T, d3)
        check("freeze legendary d10=4 thaws", lg.status == null)
    }
    run { // thawed by a fire move hit (full damage), no thaw roll consumed after being hit
        val f = mk("F", PType.FIRE); val b = mk("B", PType.GRASS); b.inflict(Status.FREEZE, false, Seq())
        val r = turn(f, 4, SampleMoves.FLAMETHROWER, b, 4, T, Seq(5, 10))  // b thaw roll 5 fails; burn d10=10 fails
        check("fire hit thaws frozen target and deals full damage (138*... = 100*1.25*1.1=138)", b.status == null && r.damageToB == 138)
    }
    run { // fire move on itself: thaws, takes half, but the turn is NOT consumed (still attacks)
        val b = mk("B", PType.GRASS); b.inflict(Status.FREEZE, false, Seq())
        val o = mk("O", PType.NORMAL)
        val r = turn(o, 2, T, b, 4, SampleMoves.FLAMETHROWER, Seq(10))   // no thaw roll; only the burn-chance d10 (fails)
        // fire vs grass 125 -> 62 self damage; B still attacks the normal-type O for 100; O's 22 loses the clash by 78
        check("self fire thaw: thawed, still attacks (100), took 62 self; O took 78", b.status == null && r.attackB == 100 && b.hp == b.maxHp - 62 && o.hp == o.maxHp - 78)
    }

    // --- sleep
    run {
        val a = mk("A", PType.NORMAL); val b = mk("B", PType.NORMAL)
        val d = Seq(6, 2)  // hypnosis acc 60 -> d10=6 ok; d3=2 turns
        turn(a, 2, SampleMoves.HYPNOSIS.copy(type = PType.NORMAL), b, 2, T, d)
        check("sleep: acc 60 -> d10, duration d3=2", b.status == Status.SLEEP && b.sleepTurns == 2 && d.sides == listOf(10, 3))
        val r1 = turn(a, 2, T, b, 4, T, Seq())            // guaranteed missed turn, no roll
        check("sleep: first turn always missed (no roll)", r1.attackB == 0 && b.status == Status.SLEEP && b.sleepTurns == 1)
        val r2 = turn(a, 2, T, b, 4, T, Seq(3))           // d4=3 no wake, miss; counter -> 0
        check("sleep: d4=3 stays asleep", r2.attackB == 0 && b.sleepTurns == 0 && b.status == Status.SLEEP)
        val r3 = turn(a, 2, T, b, 4, T, Seq())            // counter 0 -> wakes automatically, drowsy
        check("sleep: auto-wake at end of d3, drowsy turn deals no damage", b.status == null && r3.attackB == 110 && r3.damageToA == 0)
        val r4 = turn(a, 2, T, b, 4, T, Seq())
        check("after drowsy turn B hits normally", r4.damageToA == 110 - 22)
    }
    run { // early wake on d4=1; drowsy still soaks damage when its attack is lower
        val a = mk("A", PType.NORMAL); val b = mk("B", PType.NORMAL); b.inflict(Status.SLEEP, false, Seq(3))
        b.sleepGuaranteed = false
        val r = turn(a, 5, T, b, 4, T, Seq(1))   // wakes on d4=1; A 165, B 110 -> B takes 55
        check("drowsy B still takes damage when lower", b.status == null && r.damageToA == 0 && r.damageToB == 55)
        val c = mk("C", PType.NORMAL); c.inflict(Status.SLEEP, false, Seq(3)); c.sleepGuaranteed = false
        val r2 = turn(a, 2, T, c, 6, T, Seq(1))  // C wakes, 220 vs 22: would deal 198 but is drowsy
        check("drowsy: higher roll deals no damage", r2.damageToA == 0 && r2.damageToB == 0)
    }

    // --- burn
    run {
        val b = mk("B", PType.NORMAL); b.inflict(Status.BURN, false, Seq()); val a = mk("A", PType.NORMAL)
        turn(a, 1, T, b, 1, T, Seq())
        check("burn: 1/16 of max HP (440/16=27)", b.hp == b.maxHp - 27)
        val l = mk("L", PType.NORMAL, 5); l.inflict(Status.BURN, byLegendary = true, Seq())
        turn(a, 1, T, l, 1, T, Seq())
        check("burn by legendary: 1/8 (55)", l.hp == l.maxHp - 55)
    }
    run { // burn only weakens physical moves
        val b = mk("B", PType.NORMAL); b.inflict(Status.BURN, false, Seq()); val a = mk("A", PType.NORMAL)
        val spec = T.copy(category = Category.SPECIAL)
        val rp = turn(a, 1, T, b, 4, T, Seq()); val rs = turn(a, 1, T, b, 4, spec, Seq())
        check("burn: physical x0.75 (82.5->83) / special untouched (110)", rp.attackB in 82..83 && rs.attackB == 110)
    }

    // --- poison
    run {
        val b = mk("B", PType.NORMAL); b.inflict(Status.POISON, false, Seq()); val a = mk("A", PType.NORMAL)
        turn(a, 1, T, b, 1, T, Seq()); turn(a, 1, T, b, 1, T, Seq())
        check("poison: flat 1/8 (55) per turn", b.hp == b.maxHp - 110)
        val l = mk("L", PType.NORMAL); l.inflict(Status.POISON, byLegendary = true, Seq())
        repeat(3) { turn(a, 1, T, l, 1, T, Seq()) }
        check("legendary poison ramps 1/16,2/16,3/16 = 27+55+82", l.hp == l.maxHp - (27 + 55 + 82))
        l.onSwitchOut(); val before = l.hp; turn(a, 1, T, l, 1, T, Seq())
        check("switch-out resets the ramp to 1/16", before - l.hp == 27)
        check("switch-out does not cure poison", l.status == Status.POISON)
    }

    // --- confusion
    run {
        val b = mk("B", PType.NORMAL); val a = mk("A", PType.NORMAL); b.confusedTurns = 3
        val r = turn(a, 2, T, b, 4, T, Seq(2))   // d6=2 -> hurts itself for half of 110 = 55, attack lost
        check("confusion d6<=2: hurts self for half the move (55), no attack", r.attackB == 0 && b.hp == b.maxHp - 55 - 22)
        val r2 = turn(a, 2, T, b, 4, T, Seq(3))
        check("confusion d6=3: acts normally", r2.attackB == 110)
    }
    run { // confusion applied from a status move uses accuracy -> d10
        val a = mk("A", PType.NORMAL); val b = mk("B", PType.NORMAL)
        val d = Seq(2)   // acc 100 -> no chance roll; d4=2 -> 2 turns
        turn(a, 2, SampleMoves.CONFUSE_RAY, b, 2, T, d)
        check("confuse ray: acc 100, d4=2 -> 2 turns", b.confusedTurns == 2 && d.sides == listOf(4))
        val c = mk("C", PType.NORMAL); turn(a, 2, SampleMoves.CONFUSE_RAY, c, 2, T, Seq(4))
        check("confuse ray: d4=4 -> 3 turns", c.confusedTurns == 3)
        // confusion rolls on each of its turns, then ends
        val e = mk("E", PType.NORMAL); e.confusedTurns = 2
        val t1 = turn(a, 1, T, e, 1, T, Seq(5)); val t2 = turn(a, 1, T, e, 1, T, Seq(6))
        check("confusion: 2 turns each roll d6, then snaps out", e.confusedTurns == 0 && t2.log.any { it.contains("snapped out") } && !t1.log.any { it.contains("snapped out") })
    }
    dataTests()
    realDataTests("/home/claude/PokeDice/assets")
    apiTests("/home/claude/PokeDice/assets")
    rosterApiTests("/home/claude/PokeDice/assets")
    battleTests("/home/claude/PokeDice/assets")
    linkTests("/home/claude/PokeDice/assets")
    battleApiTests("/home/claude/PokeDice/assets")
    healAllTest("/home/claude/PokeDice/assets")
    expSplitTest("/home/claude/PokeDice/assets")
    encounterTests("/home/claude/PokeDice/assets")
    encounterApiTests("/home/claude/PokeDice/assets")
    formsTests("/home/claude/PokeDice/assets")
    moveLevelTests("/home/claude/PokeDice/assets")
    economyTests("/home/claude/PokeDice/assets")
    bigHpTests("/home/claude/PokeDice/assets")
    questTests("/home/claude/PokeDice/assets")
    println(if (fails == 0) "\nALL PASSED" else "\n$fails FAILED")
}
