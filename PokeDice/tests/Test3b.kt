import pokedice.core.*
import pokedice.data.*
import java.io.File

fun realDataTests(assetsDir: String) {
    val t0 = System.nanoTime()
    val dex = PokedexLoader.loadDir(File(assetsDir))
    println("  (loaded real Pokedex in ${(System.nanoTime() - t0) / 1_000_000} ms)")

    check("1025 species, ids 1..1025 contiguous", dex.species.size == 1025 && dex.species.map { it.id } == (1..1025).toList())
    check("920 moves loaded", dex.moves.size == 920)
    val perGen = dex.species.groupingBy { it.generation }.eachCount()
    check("per-generation counts 151/100/135/107/156/72/88/96/120", (1..9).map { perGen[it] } == listOf(151, 100, 135, 107, 156, 72, 88, 96, 120))
    check("every species has 1-2 types, 6 stats, a summary and a name", dex.species.all { it.types.size in 1..2 && it.baseStats.size == 6 && it.summary.isNotEmpty() && it.displayName.isNotEmpty() })
    check("every learnset move exists in the move table", dex.species.all { s -> s.learnset.all { dex.move(it.moveId) != null } })
    check("every species can learn something", dex.species.all { it.learnset.isNotEmpty() })

    val bulb = dex.species(1)!!
    check("Bulbasaur: grass/poison, gen 1, Seed Pokémon", bulb.displayName == "Bulbasaur" && bulb.types == listOf(PType.GRASS, PType.POISON) && bulb.generation == 1 && bulb.genus == "Seed Pokémon")
    check("Bulbasaur stats 45/49/49/65/65/45", bulb.baseStats.values.toList() == listOf(45, 49, 49, 65, 65, 45) && bulb.baseStatTotal == 318)
    check("Bulbasaur has Overgrow", bulb.abilities.any { it == "Overgrow" })
    check("Bulbasaur learns Tackle at level 1", bulb.learnset.any { dex.move(it.moveId)!!.name == "tackle" && it.method == LearnMethod.LEVEL_UP && it.level == 1 })
    check("Bulbasaur has TM + egg + tutor moves too", listOf(LearnMethod.MACHINE, LearnMethod.EGG, LearnMethod.TUTOR).all { m -> bulb.learnset.any { it.method == m } })
    check("official names: Mr. Mime, Nidoran♀, Ho-Oh", listOf(122, 29, 250).map { dex.species(it)!!.displayName } == listOf("Mr. Mime", "Nidoran♀", "Ho-Oh"))
    check("Pecharunt is #1025, mythical, poison/ghost", dex.species(1025)!!.let { it.name == "pecharunt" && it.mythical && it.types == listOf(PType.POISON, PType.GHOST) })
    check("evolution link: Ivysaur from Bulbasaur", dex.species(2)!!.evolvesFromId == 1 && bulb.evolvesFromId == null)

    // filters on real data
    val gen1Leg = dex.search(Pokedex.Filter(setOf(1), rarity = setOf(Pokedex.Rarity.LEGENDARY))).map { it.displayName }
    check("gen 1 legendaries = Articuno Zapdos Moltres Mewtwo", gen1Leg == listOf("Articuno", "Zapdos", "Moltres", "Mewtwo"))
    check("gen 1 mythical = Mew", dex.search(Pokedex.Filter(setOf(1), rarity = setOf(Pokedex.Rarity.MYTHICAL))).map { it.displayName } == listOf("Mew"))
    check("plenty of legendary + mythical overall", dex.species.count { it.legendary } >= 60 && dex.species.count { it.mythical } >= 20)
    check("search 'mr' finds Mr. Mime", dex.search(Pokedex.Filter(query = "mr")).any { it.id == 122 })
    check("search '#25' is Pikachu", dex.search(Pokedex.Filter(query = "#25")).map { it.displayName } == listOf("Pikachu"))
    check("dragon+flying ALL filter includes Dragonite", dex.search(Pokedex.Filter(types = setOf(PType.DRAGON, PType.FLYING), allTypes = true)).any { it.id == 149 })

    // real moves -> engine
    val byName = dex.moves.values.associateBy { it.name }
    check("Scary Face: foe Speed -2", byName["scary-face"]!!.toSpec().effects == listOf<Effect>(Effect.StageChange(Stat.SPD, -2, onSelf = false, chance = 100)))
    check("Thunder Wave: paralysis at accuracy", byName["thunder-wave"]!!.toSpec().let { it.accuracy == 90 && it.effects == listOf<Effect>(Effect.Inflict(Status.PARALYSIS, null)) })
    check("Spore: sleep, Hypnosis: sleep 60% accuracy", byName["spore"]!!.ailment == "sleep" && byName["hypnosis"]!!.accuracy == 60 && byName["hypnosis"]!!.ailment == "sleep")
    check("Ember: special fire, burn 10%", byName["ember"]!!.let { it.category == Category.SPECIAL && it.type == PType.FIRE && it.ailment == "burn" && it.ailmentChance == 10 })
    check("Ice Beam: freeze 10%", byName["ice-beam"]!!.let { it.ailment == "freeze" && it.ailmentChance == 10 })
    check("Toxic: poison, Confuse Ray: confusion", byName["toxic"]!!.ailment == "poison" && byName["confuse-ray"]!!.ailment == "confusion")
    check("Swords Dance: user Attack +2", byName["swords-dance"]!!.toSpec().effects == listOf<Effect>(Effect.StageChange(Stat.ATK, 2, onSelf = true, chance = 100)))
    check("Recover: heal 50%", byName["recover"]!!.toSpec().effects == listOf<Effect>(Effect.HealPercent(50)))
    check("Flamethrower: special fire with display name", byName["flamethrower"]!!.toSpec().let { it.name == "Flamethrower" && it.category == Category.SPECIAL })
    check("Tackle is physical normal", byName["tackle"]!!.let { it.category == Category.PHYSICAL && it.type == PType.NORMAL && it.power == 40 })
    check("shadow moves excluded, Struggle is normal", dex.moves.keys.all { it <= 10000 })

    // capture with the level picker, on real data
    var n = 0
    val roster = Roster(newId = { "r${n++}" })
    check("picker starts at 1", roster.captureLevel == 1)
    val pika = roster.capture(dex, 25, level = 5).pokemon
    check("capture at picked level 5", pika.level == 5 && pika.maxHp == 440)
    check("picker remembers last level", roster.captureLevel == 5 && roster.capture(dex, 25).pokemon.level == 5)
    check("picker clamps to 1..100", roster.capture(dex, 25, level = 500).pokemon.level == 100 && roster.captureLevel == 100 && roster.capture(dex, 25, level = 0).pokemon.level == 1)
    roster.setCaptureLevel(37); check("setCaptureLevel then capture uses it", roster.capture(dex, 1).pokemon.level == 37)
    check("level-5 Pikachu knows only level-up moves <= 5", pika.known.isNotEmpty() && pika.known.all { id -> dex.species(25)!!.learnset.any { it.moveId == id && it.method == LearnMethod.LEVEL_UP && it.level <= 5 } })
    check("capture autoAssign puts moves in slots 2+", pika.slotMoveId(1) == 0 && pika.slotMoveId(2) != 0)
    val high = roster.capture(dex, 1, level = 60).pokemon
    check("level-60 Bulbasaur knows many moves, 5 slotted", high.known.size > 10 && (2..6).all { high.slotMoveId(it) != 0 })
    val opts = pika.learnOptions(dex.species(25)!!)
    check("Pikachu has locked level-up moves and unlock-able TMs", opts.any { !it.available && it.entry.method == LearnMethod.LEVEL_UP } && opts.any { !it.available && it.entry.method == LearnMethod.MACHINE })
    check("save/load keeps capture level", Roster.fromJson(roster.toJson()).captureLevel == roster.captureLevel)

    // sprite candidates
    check("sprite urls", Sprites.front(25).first().endsWith("/other/showdown/25.gif") && Sprites.back(25)[2].endsWith("/back/25.png") && Sprites.still(25).first().endsWith("/pokemon/25.png") && Sprites.artwork(25).endsWith("official-artwork/25.png"))

    // end to end: real Charizard (L50) vs real Venusaur (L50) through the engine
    val zard = roster.capture(dex, 6, level = 50).pokemon; val saur = roster.capture(dex, 3, level = 50).pokemon
    val a = zard.toCombatant(dex); val b = saur.toCombatant(dex)
    val fire = (2..6).firstOrNull { zard.slotMoveId(it) != 0 && zard.choiceFor(it, dex).move.type == PType.FIRE && zard.choiceFor(it, dex).move.category != Category.STATUS }
    println("  (Charizard fire slot: $fire, moves: " + zard.slots.map { dex.move(it)?.displayName ?: "-" } + ")")
    check("real Charizard has a damaging fire move slotted", fire != null)
    if (fire != null) {
        val r = BattleEngine.resolveTurn(a, zard.choiceFor(fire, dex), b, saur.choiceFor(2, dex), Fixed(10))
        println("  " + r.log.joinToString(" | "))
        check("Charizard's fire move is super effective vs Venusaur's grass", r.log.contains("It's super effective!"))
    }
}
