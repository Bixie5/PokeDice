import pokedice.core.*
import pokedice.data.*

private fun sp(id: Int, n: String, gen: Int, vararg t: PType, leg: Boolean = false, myth: Boolean = false,
               ls: List<LearnEntry> = emptyList(), hp: Int = 50) =
    Species(id, n, gen, t.toList(), legendary = leg, mythical = myth, baseStats = mapOf("hp" to hp, "atk" to 50), learnset = ls)

private fun lv(id: Int, l: Int) = LearnEntry(id, LearnMethod.LEVEL_UP, l)

fun testDex(): Pokedex {
    val species = listOf(
        sp(1, "bulbasaur", 1, PType.GRASS, PType.POISON, ls = listOf(lv(33, 1), lv(45, 1), lv(22, 3), lv(75, 10),
            LearnEntry(86, LearnMethod.MACHINE), LearnEntry(184, LearnMethod.EGG)), hp = 45),
        sp(4, "charmander", 1, PType.FIRE, ls = listOf(lv(33, 1), lv(52, 7)), hp = 39),
        sp(25, "pikachu", 1, PType.ELECTRIC, hp = 35),
        sp(150, "mewtwo", 1, PType.PSYCHIC, leg = true, hp = 106),
        sp(151, "mew", 1, PType.PSYCHIC, myth = true, hp = 100),
        sp(152, "chikorita", 2, PType.GRASS, hp = 45),
        sp(250, "ho-oh", 2, PType.FIRE, PType.FLYING, leg = true, hp = 106),
    )
    val moves = listOf(
        MoveData(33, "tackle", PType.NORMAL, Category.PHYSICAL, 40, 100, 35),
        MoveData(45, "growl", PType.NORMAL, Category.STATUS, accuracy = 100, statChanges = listOf(StatChange(Stat.ATK, -1))),
        MoveData(22, "vine-whip", PType.GRASS, Category.PHYSICAL, 45, 100, 25),
        MoveData(75, "razor-leaf", PType.GRASS, Category.PHYSICAL, 55, 95, 25),
        MoveData(52, "ember", PType.FIRE, Category.SPECIAL, 40, 100, 25, ailment = "burn", ailmentChance = 10),
        MoveData(86, "thunder-wave", PType.ELECTRIC, Category.STATUS, accuracy = 90, ailment = "paralysis"),
        MoveData(184, "scary-face", PType.NORMAL, Category.STATUS, accuracy = 100, statChanges = listOf(StatChange(Stat.SPD, -2))),
        MoveData(14, "swords-dance", PType.NORMAL, Category.STATUS, statChanges = listOf(StatChange(Stat.ATK, 2)), targetsUser = true),
        MoveData(105, "recover", PType.NORMAL, Category.STATUS, healingPercent = 50, targetsUser = true),
        MoveData(1, "power-up-punch", PType.FIGHTING, Category.PHYSICAL, 40, 100, 20, statChanges = listOf(StatChange(Stat.ATK, 1)), statChance = 100),
    ).associateBy { it.id }
    return Pokedex(species, moves)
}

fun dataTests() {
    // ---- json
    val j = mapOf("a" to listOf(1, 2.5, "x\"y\n\u00e9", null, true), "b" to mapOf("c" to -3))
    val back = Json.parse(Json.write(j)).obj()
    check("json roundtrip", back["a"].list()[2] == "x\"y\n\u00e9" && back["a"].list()[1] == 2.5 && back["b"].obj()["c"] == -3L && back["a"].list()[3] == null)
    check("json whitespace + unicode escape", Json.parse(" { \"k\" : [ 1 , \"\\u0041\" ] } ").obj()["k"].list()[1] == "A")

    val dex = testDex()
    // ---- pokedex search / filter / sort
    check("all species by number", dex.search().map { it.id } == listOf(1, 4, 25, 150, 151, 152, 250))
    check("filter gen 2", dex.search(Pokedex.Filter(generations = setOf(2))).map { it.id } == listOf(152, 250))
    check("filter type grass", dex.search(Pokedex.Filter(types = setOf(PType.GRASS))).map { it.id } == listOf(1, 152))
    check("filter types ANY fire|grass", dex.search(Pokedex.Filter(types = setOf(PType.FIRE, PType.GRASS))).map { it.id } == listOf(1, 4, 152, 250))
    check("filter types ALL fire+flying", dex.search(Pokedex.Filter(types = setOf(PType.FIRE, PType.FLYING), allTypes = true)).map { it.id } == listOf(250))
    check("legendary only", dex.search(Pokedex.Filter(rarity = setOf(Pokedex.Rarity.LEGENDARY))).map { it.id } == listOf(150, 250))
    check("mythical only", dex.search(Pokedex.Filter(rarity = setOf(Pokedex.Rarity.MYTHICAL))).map { it.id } == listOf(151))
    check("both rarities", dex.search(Pokedex.Filter(rarity = Pokedex.Rarity.values().toSet())).size == 3)
    check("search by name part", dex.search(Pokedex.Filter(query = "MEW")).map { it.id } == listOf(150, 151))
    check("search by number #025", dex.search(Pokedex.Filter(query = "#025")).map { it.id } == listOf(25))
    check("combined filters gen1+psychic+legendary", dex.search(Pokedex.Filter(setOf(1), setOf(PType.PSYCHIC), rarity = setOf(Pokedex.Rarity.LEGENDARY))).map { it.id } == listOf(150))
    check("sort name desc", dex.search(sort = Pokedex.SortKey.NAME, descending = true).first().name == "pikachu")
    check("sort stats asc then id", dex.search(sort = Pokedex.SortKey.STATS).first().id == 25)
    check("hyphenated display name", dex.species(250)!!.displayName == "Ho Oh")

    // ---- move -> engine spec
    val sf = dex.move(184)!!.toSpec()
    check("scary face: foe SPD -2", sf.effects == listOf<Effect>(Effect.StageChange(Stat.SPD, -2, onSelf = false, chance = 100)))
    check("thunder wave: paralysis, chance = accuracy (null)", dex.move(86)!!.toSpec().let { it.accuracy == 90 && it.effects == listOf<Effect>(Effect.Inflict(Status.PARALYSIS, null)) })
    check("ember: burn 10%", dex.move(52)!!.toSpec().effects == listOf<Effect>(Effect.Inflict(Status.BURN, 10)))
    check("swords dance targets user", (dex.move(14)!!.toSpec().effects[0] as Effect.StageChange).onSelf)
    check("damaging move atk+1 buffs user", (dex.move(1)!!.toSpec().effects[0] as Effect.StageChange).onSelf)
    check("recover heals 50%", dex.move(105)!!.toSpec().effects == listOf<Effect>(Effect.HealPercent(50)))
    check("null accuracy -> 100", MoveData(9, "swift", PType.NORMAL, Category.SPECIAL).toSpec().accuracy == 100)

    // ---- roster: capture / team / base
    var n = 0
    val roster = Roster(newId = { "id${n++}" })
    val res = (1..7).map { roster.capture(dex, 1) }
    check("first 6 captures join team, 7th goes to base only", res.take(6).all { it.toTeam } && !res[6].toTeam)
    check("team has 6, base lists all 7", roster.team.size == 6 && roster.base.size == 7 && roster.storage.size == 1)
    check("duplicates are separate individuals", roster.base.map { it.uid }.toSet().size == 7)
    roster.base[0].gainExp(120, dex)
    check("individuals are independent", roster.base[0].level == 2 && roster.base[1].level == 1)
    check("addToTeam refuses when full", !roster.addToTeam("id6"))
    check("release removes from team and base", roster.release("id0") && roster.team.size == 5 && roster.base.size == 6 && roster.find("id0") == null)
    check("addToTeam works after a slot frees", roster.addToTeam("id6") && roster.team.size == 6)
    check("capture after release fills next team slot", roster.removeFromTeam("id1").let { roster.capture(dex, 4).toTeam })
    check("release unknown uid -> false", !roster.release("nope"))
    check("moveInTeam reorders", roster.moveInTeam(0, 2) && roster.team.size == 6)

    // ---- starting moves + slots
    val b = roster.capture(dex, 1, level = 1).pokemon   // at level 1: tackle, growl
    check("level-1 bulbasaur knows tackle+growl", b.known == listOf(33, 45))
    check("autoAssign fills slots 2.. in order, slot 1 nil", b.slots.toList() == listOf(0, 33, 45, 0, 0, 0))
    check("slot 1 is locked", b.assign(1, 33) == SlotResult.LOCKED_SLOT && b.slotMoveId(1) == 0)
    check("can't assign an unknown move", b.assign(4, 22) == SlotResult.NOT_KNOWN)
    check("assign to slot 6 (200 strength)", b.assign(6, 33) == SlotResult.OK && b.slotMoveId(6) == 33 && b.slotMoveId(2) == 0)
    check("slot strength mapping", (1..6).map { BattleMath.slotValue(it) } == listOf(0, 20, 50, 100, 150, 200))
    check("swap slots", b.swapSlots(3, 6) == SlotResult.OK && b.slotMoveId(3) == 33 && b.slotMoveId(6) == 45)
    check("clear slot", b.clearSlot(3) == SlotResult.OK && b.slotMoveId(3) == 0 && b.clearSlot(1) == SlotResult.LOCKED_SLOT)
    val bulb = dex.species(1)!!
    check("learn options: vine whip locked until L3", b.learnOptions(bulb).first { it.entry.moveId == 22 }.available.not())
    check("learn too early", b.learn(22, bulb) == LearnResult.LEVEL_TOO_LOW)
    check("TM needs its condition", b.learn(86, bulb) == LearnResult.CONDITION_NOT_MET && b.learn(86, bulb, setOf(LearnMethod.MACHINE)) == LearnResult.LEARNED)
    check("not in learnset", b.learn(52, bulb) == LearnResult.NOT_IN_LEARNSET)
    check("already known", b.learn(33, bulb) == LearnResult.ALREADY_KNOWN)
    val g = b.gainExp(120 + 276, dex)   // L1->L2 (120), then L2->L3 needs 296: 276 not enough
    check("exp carries, levels via formula", b.level == 2 && b.exp == 276 && g.levelsGained == 1 && g.newMoves.isEmpty())
    val g2 = b.gainExp(20, dex)
    check("level 3 learns vine whip automatically", b.level == 3 && g2.newMoves == listOf(22) && 22 in b.known)
    check("HP grows with level (440 at L3? no: 400+20=420)", b.maxHp == 420 && b.hp == 420)
    b.forget(22); check("forget clears known + slot", 22 !in b.known)

    // ---- save / load
    b.setHp(100); b.nickname = "Bulby"
    val txt = roster.toJson()
    val loaded = Roster.fromJson(txt, newId = { "x" })
    check("roundtrip keeps counts + team order", loaded.base.size == roster.base.size && loaded.team.map { it.uid } == roster.team.map { it.uid })
    val lb = loaded.find(b.uid)!!
    check("roundtrip keeps hp, nickname, slots, known", lb.hp == 100 && lb.nickname == "Bulby" && lb.slots.toList() == b.slots.toList() && lb.known == b.known)

    // ---- engine bridge
    val c = lb.toCombatant(dex)
    check("combatant from caught pokemon", c.name == "Bulby" && c.hp == 100 && c.level == 3 && c.types == listOf(PType.GRASS, PType.POISON) && !c.legendary)
    check("slot 1 and empty slots are the nil move", lb.choiceFor(1, dex).move === NIL_MOVE && lb.choiceFor(3, dex).move === NIL_MOVE)
    val lg = roster.capture(dex, 150, 50).pokemon.toCombatant(dex)
    check("legendary flag carried", lg.legendary && lg.maxHp == BattleMath.maxHpForLevel(50))
    val fighter = roster.capture(dex, 4, 10).pokemon
    val ch = fighter.choiceFor(fighter.slots.indexOfFirst { it == 52 } + 1, dex)
    check("ember slot -> Ember MoveSpec", ch.move.name == "Ember" && ch.slot >= 2)
    // quick end-to-end: two saved pokemon fight one turn through the engine
    val foe = roster.capture(dex, 1, 10).pokemon
    val me = fighter.toCombatant(dex); val them = foe.toCombatant(dex)
    val r = BattleEngine.resolveTurn(me, fighter.choiceFor(ch.slot, dex), them, foe.choiceFor(2, dex), Fixed(10))
    check("end-to-end turn runs with real roster data (fire vs grass/poison)", r.attackA > r.attackB && them.hp < them.maxHp)
    fighter.applyBattleState(me); check("battle state written back", fighter.hp == me.hp)
}
