package pokedice.data

import pokedice.core.*

/**
 * The single entry point the UI talks to: call(method, jsonArgs) -> jsonResult.
 * The Android app wires this to a WebView JavaScript bridge; the desktop preview wires it to HTTP.
 * Either way the screens run on exactly this logic.
 *
 * Every reply is {"ok":true,"data":...} or {"ok":false,"error":"..."}.
 */
class Api(private val dex: Pokedex, private val store: Store, teamSize: Int = 6) {

    /** Where the roster is saved (a file on the phone). */
    interface Store {
        fun load(): String?
        fun save(text: String)
    }

    val roster: Roster = store.load()?.let { runCatching { Roster.fromJson(it, teamSize) }.getOrNull() } ?: Roster(teamSize)

    val link = BattleLink(dex)
    private var outcomeApplied = false

    private val children: Map<Int?, List<Species>> = dex.species.groupBy { it.evolvesFromId }

    fun call(method: String, args: String = "{}"): String = try {
        val a = if (args.isBlank()) emptyMap() else Json.parse(args).obj()
        Json.write(mapOf("ok" to true, "data" to dispatch(method, a)))
    } catch (e: Exception) {
        Json.write(mapOf("ok" to false, "error" to (e.message ?: e.toString())))
    }

    private fun dispatch(method: String, a: Map<String, Any?>): Any? = when (method) {
        "meta" -> meta()
        "search" -> search(a)
        "species" -> speciesDetail(dex.species(a["id"].int()) ?: error("Unknown Pokemon ${a["id"]}"))
        "move" -> moveDetail(dex.move(a["id"].int()) ?: error("Unknown move ${a["id"]}"))
        "capture" -> capture(a)
        "setCaptureLevel" -> { roster.setCaptureLevel(a["level"].int()); save(); roster.captureLevel }
        "roster" -> rosterList()
        "pokemon" -> pokemonDetail(mine(a))
        "evolve" -> evolve(a)
        "release" -> { val p = mine(a); val ok = roster.release(p.uid); save(); mapOf("released" to ok) }
        "teamAdd" -> { val ok = roster.addToTeam(mine(a).uid); save(); if (!ok) error("Team is full (${roster.teamSize})."); rosterList() }
        "teamRemove" -> { roster.removeFromTeam(mine(a).uid); save(); rosterList() }
        "teamMove" -> { roster.moveInTeam(a["from"].int(), a["to"].int()); save(); rosterList() }
        "assign" -> slotOp(a) { p -> p.assign(a["slot"].int(), a["move"].int()) }
        "clearSlot" -> slotOp(a) { p -> p.clearSlot(a["slot"].int()) }
        "swapSlots" -> slotOp(a) { p -> p.swapSlots(a["a"].int(), a["b"].int()) }
        "autoSlots" -> { val p = mine(a); p.autoAssign(); save(); pokemonDetail(p) }
        "learn" -> learnMove(a)
        "forget" -> { val p = mine(a); p.forget(a["move"].int()); save(); pokemonDetail(p) }
        "rename" -> { val p = mine(a); p.nickname = (a["name"] as String?)?.trim()?.take(24)?.ifBlank { null }; save(); pokemonDetail(p) }
        "setHp" -> { val p = mine(a); p.setHp(a["hp"].int()); save(); pokemonDetail(p) }
        "healAll" -> { roster.base.forEach { it.fullHeal() }; save(); rosterList() }
        "heal" -> { val p = mine(a); p.fullHeal(); save(); pokemonDetail(p) }
        "addExp" -> addExp(a)
        "bHost" -> { checkTeam(); outcomeApplied = false; val port = link.host(playerName(a)) { roster.team.map { it.toJson() } }; mapOf("port" to port, "ips" to BattleLink.localAddresses()) }
        "bJoin" -> { checkTeam(); outcomeApplied = false; link.join(playerName(a), a["ip"].str(), a["port"].intOrNull() ?: BattleLink.PORT, roster.team.map { it.toJson() }); true }
        "bState" -> link.state() + mapOf("applied" to outcomeApplied)
        "bLead" -> { link.lead(a["idx"].int()); true }
        "bAct" -> { link.act(a["kind"].str(), a["n"].int()); true }
        "bLeave" -> { link.close(); true }
        "bActWild" -> { link.actWild(a["kind"].str(), a["n"].int()); true }
        "roll" -> dice.roll(a["sides"].int().coerceIn(2, 100))
        "encBases" -> encBases(a["q"] as String? ?: "")
        "encStart" -> encStart(a)
        "encState" -> encView()
        "encRoll" -> { val e = enc ?: error("No list yet."); val v = a["value"].intOrNull() ?: dice.roll(Encounter.SIZE); e.roll(v); save(); encView()!! + mapOf("rolled" to v) }
        "encFight" -> encFight(a)
        "encCapture" -> encCapture()
        "encEnd" -> { enc = null; save(); true }
        "bFinish" -> finishBattle()
        else -> error("Unknown method '$method'")
    }

    private val dice: Dice = RandomDice()
    private val info = EvolutionInfo(dex)
    private var enc: Encounter? = store.load()?.let { runCatching { Encounter.fromJson(Json.parse(it).obj()["encounter"].obj()) }.getOrNull() }

    /** Roster JSON plus the open Random Pokemon list, so neither is lost if the app is closed. */
    private fun save() {
        val m = LinkedHashMap(Json.parse(roster.toJson()).obj())
        enc?.let { m["encounter"] = it.toJson() }
        store.save(Json.write(m))
    }

    // ---------------------------------------------------------------- meta + search

    private fun meta() = mapOf(
        "species" to dex.species.size, "forms" to dex.forms.size, "moves" to dex.moves.size,
        "generations" to dex.species.map { it.generation }.distinct().sorted(),
        "types" to PType.values().map { it.name.lowercase() },
        "captureLevel" to roster.captureLevel, "teamSize" to roster.teamSize, "teamCount" to roster.team.size,
        "caught" to roster.base.size,
    )

    private fun search(a: Map<String, Any?>): Any {
        val filter = Pokedex.Filter(
            generations = (a["gens"] as List<*>?).orEmpty().map { it.int() }.toSet(),
            types = (a["types"] as List<*>?).orEmpty().map { PType.parse(it.str()) }.toSet(),
            allTypes = a["allTypes"] == true,
            rarity = (a["rarity"] as List<*>?).orEmpty().map { Pokedex.Rarity.valueOf(it.str().uppercase()) }.toSet(),
            query = (a["q"] as String?).orEmpty(),
            showForms = a["forms"] == true,
            formKinds = (a["formKinds"] as List<*>?).orEmpty().map { it.str() }.toSet(),
        )
        val sort = (a["sort"] as String?)?.let { Pokedex.SortKey.valueOf(it.uppercase()) } ?: Pokedex.SortKey.NUMBER
        val found = dex.search(filter, sort, a["desc"] == true)
        return mapOf("total" to found.size, "items" to found.map {
            mapOf("id" to it.id, "dex" to it.speciesId, "n" to it.displayName, "t" to it.types.map { t -> t.name.lowercase() }, "g" to it.generation,
                "lg" to it.legendary, "my" to it.mythical, "kind" to it.formKind, "region" to it.region)
        })
    }

    // ---------------------------------------------------------------- details

    private fun speciesDetail(s: Species): Map<String, Any?> {
        val statNames = listOf("HP" to "hp", "Attack" to "attack", "Defense" to "defense",
            "Sp. Atk" to "special-attack", "Sp. Def" to "special-defense", "Speed" to "speed")
        fun brief(e: LearnEntry): Map<String, Any?>? = dex.move(e.moveId)?.let { m ->
            mapOf("id" to m.id, "n" to m.displayName, "t" to m.type.name.lowercase(), "c" to m.category.name.lowercase(),
                "pw" to m.power, "ac" to m.accuracy, "lv" to e.level)
        }
        fun group(method: LearnMethod) = s.learnset.filter { it.method == method }.mapNotNull { brief(it) }
            .sortedWith(compareBy({ it["lv"] as Int }, { it["n"] as String }))
        return mapOf(
            "id" to s.id, "dex" to s.speciesId, "kind" to s.formKind, "region" to s.region, "battleOnly" to s.battleOnly,
            "art" to s.artFlags, "forms" to formsList(s), "cosmetic" to cosmeticList(s),
            "n" to s.displayName, "g" to s.generation, "t" to s.types.map { it.name.lowercase() },
            "lg" to s.legendary, "my" to s.mythical, "bb" to s.baby,
            "genus" to s.genus, "summary" to s.summary,
            "heightM" to s.heightDm / 10.0, "weightKg" to s.weightHg / 10.0,
            "abilities" to s.abilities,
            "stats" to statNames.map { (label, key) -> mapOf("k" to label, "v" to (s.baseStats[key] ?: 0)) },
            "total" to s.baseStatTotal,
            "evolution" to evolution(s),
            "defenses" to PType.values().associate { atk -> atk.name.lowercase() to TypeChart.against(atk, s.types) },
            "moves" to mapOf(
                "levelUp" to group(LearnMethod.LEVEL_UP), "machine" to group(LearnMethod.MACHINE),
                "egg" to group(LearnMethod.EGG), "tutor" to group(LearnMethod.TUTOR),
            ),
        )
    }

    private fun formChip(f: Species) = mapOf(
        "id" to f.id, "n" to f.displayName, "kind" to f.formKind, "region" to f.region, "art" to f.artFlags,
        "t" to f.types.map { it.name.lowercase() },
    )

    /** Every real alternate form of this Pokemon's species (the base species first), for the form strip on its page. */
    private fun formsList(s: Species): List<Map<String, Any?>> {
        val fs = dex.formsOf(s.speciesId)
        if (fs.isEmpty()) return emptyList()
        val base = dex.species(s.speciesId) ?: return emptyList()
        return (listOf(base) + fs).map { formChip(it) + mapOf("current" to (it.id == s.id)) }
    }

    /** Cosmetic forms for the About section: own-id ones link to a page, pattern ones only have artwork. */
    private fun cosmeticList(s: Species): List<Map<String, Any?>> {
        val own = dex.cosmeticsOf(s.speciesId).map { c ->
            mapOf("id" to c.id, "n" to c.cosmeticName.ifEmpty { c.displayName }, "art" to c.artFlags, "current" to (c.id == s.id))
        }
        val pats = dex.patternsOf(s.speciesId).map { p -> mapOf("stem" to p.stem, "n" to p.name, "art" to p.artFlags, "default" to p.isDefault) }
        return own + pats
    }

    /** Regional evolutions: species -> the regional form it evolves from (Meowth-Galar -> Perrserker...). */
    private val regionalVia: Map<String, String> = mapOf(
        "perrserker" to "meowth-galar", "obstagoon" to "linoone-galar", "cursola" to "corsola-galar",
        "sirfetchd" to "farfetchd-galar", "mr-rime" to "mr-mime-galar", "runerigus" to "yamask-galar",
        "overqwil" to "qwilfish-hisui", "sneasler" to "sneasel-hisui", "basculegion" to "basculin-white-striped",
    )
    private val formByName: Map<String, Species> by lazy { dex.forms.associateBy { it.name } }

    /**
     * The whole evolution family as a flat list; each node says which node it evolves from.
     * Every node lists its alternate forms as "variants" (clickable), and a species reached
     * through a regional form carries "via" (that form's id) so the chain shows the right branch.
     */
    private fun evolution(s0: Species): Map<String, Any?> {
        val s = dex.species(s0.speciesId) ?: s0
        var root = s
        while (root.evolvesFromId != null) root = dex.species(root.evolvesFromId!!) ?: break
        val nodes = mutableListOf<Map<String, Any?>>()
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val via = regionalVia[cur.name]?.let { formByName[it] }
            val variants = dex.formsOf(cur.id).map { formChip(it) }
            nodes += mapOf("id" to cur.id, "n" to cur.displayName, "t" to cur.types.map { it.name.lowercase() }, "from" to cur.evolvesFromId, "lvl" to cur.evolvesAtLevel,
                "variants" to variants, "via" to via?.id, "viaName" to via?.displayName, "art" to cur.artFlags)
            queue.addAll(children[cur.id].orEmpty())
        }
        return mapOf("current" to s0.id, "nodes" to nodes)
    }

    private fun moveDetail(m: MoveData): Map<String, Any?> = mapOf(
        "id" to m.id, "n" to m.displayName, "t" to m.type.name.lowercase(), "c" to m.category.name.lowercase(),
        "pw" to m.power, "ac" to m.accuracy, "pp" to m.pp, "pr" to m.priority, "summary" to m.summary,
        "game" to describeInGame(m),
    )

    /** Plain-English lines explaining what the move does under this game's rules. */
    fun describeInGame(m: MoveData): List<String> {
        val spec = m.toSpec()
        val lines = mutableListOf<String>()
        lines += if (m.category == Category.STATUS) "Deals no damage; its attack value is 0 in any slot."
        else "Attack strength comes from the slot it sits in (2=20, 3=50, 4=100, 5=150, 6=200)."
        for (e in spec.effects) {
            val pct = e.chance ?: spec.accuracy
            val chance = if (pct >= 100) "" else " ($pct% chance)"
            lines += when (e) {
                is Effect.Inflict -> "Can leave the target ${e.status.label}$chance." +
                    if (e.chance == null) " The chance equals the move's accuracy." else ""
                is Effect.Confuse -> "Can confuse the target$chance."
                is Effect.StageChange -> {
                    val who = if (e.onSelf) "the user's" else "the target's"
                    val what = when (e.stat) { Stat.ATK -> "attack"; Stat.DEF -> "defense"; Stat.SPD -> "speed" }
                    val verb = if (e.delta > 0) "Raises" else "Lowers"
                    "$verb $who $what by ${kotlin.math.abs(e.delta)} stage(s)$chance."
                }
                is Effect.HealPercent -> "Heals the user for ${e.percent}% of its max HP."
                is Effect.Heal -> "Heals the user for ${e.amount} HP."
                is Effect.Recoil -> "The user takes ${e.amount} recoil damage."
            }
        }
        if (m.category != Category.STATUS && spec.effects.isNotEmpty()) lines += "Side effects only trigger if the attack lands."
        return lines
    }

    // ---------------------------------------------------------------- my pokemon

    private fun mine(a: Map<String, Any?>): CaughtPokemon =
        roster.find(a["uid"].str()) ?: error("That Pokemon is no longer in your collection.")

    private fun card(p: CaughtPokemon): Map<String, Any?> {
        val s = dex.species(p.speciesId)
        return mapOf(
            "uid" to p.uid, "id" to p.speciesId, "n" to p.fullName(dex), "species" to (s?.displayName ?: "?"),
            "t" to (s?.types ?: emptyList()).map { it.name.lowercase() },
            "lv" to p.level, "hp" to p.hp, "maxHp" to p.maxHp, "xp" to p.exp, "xpNext" to p.expToNext,
            "team" to roster.isOnTeam(p.uid),
        )
    }

    private fun rosterList(): Map<String, Any?> = mapOf(
        "team" to roster.team.map { card(it) },
        "base" to roster.base.map { card(it) },
        "teamSize" to roster.teamSize, "teamCount" to roster.team.size,
    )

    private fun moveBrief(id: Int): Map<String, Any?>? = dex.move(id)?.let { m ->
        mapOf("id" to m.id, "n" to m.displayName, "t" to m.type.name.lowercase(), "c" to m.category.name.lowercase(),
            "pw" to m.power, "ac" to m.accuracy)
    }

    private fun pokemonDetail(p: CaughtPokemon): Map<String, Any?> {
        val s = dex.species(p.speciesId) ?: error("Unknown species ${p.speciesId}")
        val methodName = { m: LearnMethod -> m.name.lowercase() }
        return card(p) + mapOf(
            "nick" to p.nickname,
            "slots" to (1..CaughtPokemon.SLOT_COUNT).map { slot ->
                mapOf("slot" to slot, "value" to BattleMath.slotValue(slot), "locked" to (slot == 1),
                    "move" to moveBrief(p.slotMoveId(slot)))
            },
            "known" to p.known.mapNotNull { id -> moveBrief(id)?.plus("slot" to (1..6).firstOrNull { p.slotMoveId(it) == id }) },
            "learnable" to p.learnOptions(s).mapNotNull { o ->
                moveBrief(o.entry.moveId)?.plus(mapOf("method" to methodName(o.entry.method), "lvReq" to o.entry.level, "ok" to o.available, "lvOk" to (p.level >= o.entry.level)))
            },
            "evolutions" to dex.species.filter { it.evolvesFromId == p.speciesId }.map { c ->
                mapOf("id" to c.id, "n" to c.displayName, "t" to c.types.map { it.name.lowercase() }, "lvl" to c.evolvesAtLevel,
                    "ok" to (c.evolvesAtLevel?.let { p.level >= it } ?: true))
            },
            "expToNextAbs" to p.expToNext, "maxLevel" to (p.level >= BattleMath.MAX_LEVEL),
        )
    }

    private fun slotOp(a: Map<String, Any?>, op: (CaughtPokemon) -> SlotResult): Any {
        val p = mine(a)
        when (op(p)) {
            SlotResult.OK -> {}
            SlotResult.LOCKED_SLOT -> error("Slot 1 is always nil. Moves go in slots 2-6.")
            SlotResult.NOT_KNOWN -> error("That move isn't known yet.")
        }
        save(); return pokemonDetail(p)
    }

    /** Evolves one of the player's Pokemon: by level where the games use a level, otherwise [conditionMet] is needed (stone, trade...). */
    private fun evolve(a: Map<String, Any?>): Any {
        val p = mine(a)
        val to = dex.species(a["to"].int()) ?: error("Unknown Pokemon.")
        require(to.evolvesFromId == p.speciesId) { "That isn't an evolution of this Pokemon." }
        val need = to.evolvesAtLevel
        if (need != null) require(p.level >= need) { "${to.displayName} needs level $need (this Pokemon is level ${p.level})." }
        else require(a["conditionMet"] == true) { "Confirm the evolution condition was met." }
        p.evolveTo(to.id)
        save(); return pokemonDetail(p)
    }

    /** [conditionMet] = the player confirms the TM/tutor/egg requirement was met at the table. */
    private fun learnMove(a: Map<String, Any?>): Any {
        val p = mine(a)
        val s = dex.species(p.speciesId) ?: error("Unknown species")
        val unlocked = if (a["conditionMet"] == true) LearnMethod.values().toSet() else emptySet()
        when (p.learn(a["move"].int(), s, unlocked)) {
            LearnResult.LEARNED -> {}
            LearnResult.ALREADY_KNOWN -> error("Already known.")
            LearnResult.NOT_IN_LEARNSET -> error("This Pokemon can't learn that move.")
            LearnResult.LEVEL_TOO_LOW -> error("Level too low for that move.")
            LearnResult.CONDITION_NOT_MET -> error("Condition for that move isn't met.")
        }
        // If a slot 2-6 is free, put the new move there so it's usable straight away.
        (CaughtPokemon.ASSIGNABLE_SLOTS).firstOrNull { p.slotMoveId(it) == 0 }?.let { p.assign(it, a["move"].int()) }
        save(); return pokemonDetail(p)
    }

    private fun addExp(a: Map<String, Any?>): Any {
        val p = mine(a)
        val g = p.gainExp(a["amount"].int().coerceAtLeast(0), dex)
        (CaughtPokemon.ASSIGNABLE_SLOTS).let { slots ->
            g.newMoves.forEach { id -> slots.firstOrNull { p.slotMoveId(it) == 0 }?.let { p.assign(it, id) } }
        }
        save()
        return pokemonDetail(p) + mapOf("levelsGained" to g.levelsGained, "newMoves" to g.newMoves.mapNotNull { moveBrief(it) })
    }

    // ---------------------------------------------------------------- random pokemon picker

    private fun speciesBrief(s: Species) = mapOf("id" to s.id, "n" to s.displayName, "t" to s.types.map { it.name.lowercase() })

    private fun encBases(q: String): Any {
        val query = q.trim().lowercase()
        val pool = dex.species + dex.forms.filter { Encounter.canAppearWild(it) }
        val list = pool.filter { query.isEmpty() && info.isBase(it.id) || query.isNotEmpty() && (it.displayName.lowercase().contains(query) || it.name.contains(query)) }.take(40)
        return list.map { s ->
            val why = Encounter.nominationProblem(dex, info, s.id)
            speciesBrief(s) + mapOf("ok" to (why == null), "why" to why)
        }
    }

    private fun encStart(a: Map<String, Any?>): Any {
        val ids = a["ids"].list().map { it.int() }
        val count = a["count"].int()
        require(count in 1..Encounter.MAX_NOMINATIONS) { "Choose 1 to 6 Pokemon to nominate." }
        require(ids.size == count) { "You rolled $count, so nominate exactly $count Pokemon (you picked ${ids.size})." }
        enc = Encounter.generate(dex, info, roster.base, roster.team, ids)
        save(); return encView()!!
    }

    private fun encView(): Map<String, Any?>? {
        val e = enc ?: return null
        val cur = e.current
        return mapOf(
            "entries" to e.entries.map { en ->
                val s = dex.species(en.speciesId)!!
                speciesBrief(s) + mapOf("num" to en.n, "lv" to en.level, "src" to en.source, "legendary" to s.isLegendary)
            },
            "pos" to e.pos, "phase" to e.phase.name.lowercase(), "last" to e.lastRoll, "won" to e.won, "captured" to e.captured,
            "currentId" to cur?.speciesId, "currentName" to cur?.let { dex.species(it.speciesId)?.displayName }, "currentLv" to cur?.level,
        )
    }

    private fun encFight(a: Map<String, Any?>): Any {
        val e = enc ?: error("No list yet.")
        check(e.phase == Encounter.Phase.CHOSEN) { "Roll the d20 first." }
        checkTeam()
        val cur = e.current!!
        val wild = Roster(6).capture(dex, cur.speciesId, cur.level).pokemon
        outcomeApplied = false
        link.solo(playerName(a), roster.team.map { it.toJson() }, wild.toJson(), a["auto"] == true)
        return true
    }

    private fun encCapture(): Any {
        val e = enc ?: error("No list yet.")
        check(e.phase == Encounter.Phase.FOUGHT && e.won) { "You need to win the battle first." }
        check(!e.captured) { "Already captured." }
        val cur = e.current!!
        val r = roster.capture(dex, cur.speciesId, cur.level)
        e.captured = true; save()
        return mapOf("uid" to r.pokemon.uid, "name" to (dex.species(cur.speciesId)?.displayName ?: "?"), "level" to cur.level, "toTeam" to r.toTeam)
    }

    // ---------------------------------------------------------------- battle

    private fun playerName(a: Map<String, Any?>) = (a["name"] as String?)?.trim()?.take(24)?.ifBlank { null } ?: "Trainer"

    private fun checkTeam() {
        if (roster.team.isEmpty()) error("Your team is empty. Capture a Pokemon first.")
        if (roster.team.all { it.hp <= 0 }) error("All of your team's Pokemon have fainted. Heal one first.")
    }

    /** Copies the finished battle's HP and EXP back onto this phone's roster (once). */
    private fun finishBattle(): Any {
        val st = link.state()
        val outcome = (st["outcome"] as List<*>?)?.map { it.obj() } ?: error("The battle isn't finished yet.")
        if (outcomeApplied) return mapOf("applied" to false, "results" to emptyList<Any>())
        val results = outcome.mapNotNull { o ->
            val p = roster.find(o["uid"].str()) ?: return@mapNotNull null
            p.setHp(o["hp"].int())
            val xp = o["exp"].int()
            val g = if (xp > 0) p.gainExp(xp, dex) else GainResult(0, emptyList())
            g.newMoves.forEach { id -> CaughtPokemon.ASSIGNABLE_SLOTS.firstOrNull { p.slotMoveId(it) == 0 }?.let { p.assign(it, id) } }
            mapOf("uid" to p.uid, "n" to p.fullName(dex), "id" to p.speciesId, "exp" to xp, "lv" to p.level, "levelsGained" to g.levelsGained,
                "hp" to p.hp, "maxHp" to p.maxHp, "newMoves" to g.newMoves.mapNotNull { moveBrief(it) })
        }
        if (st["role"] == "solo") enc?.let { e -> if (e.phase == Encounter.Phase.CHOSEN) e.fought(st["view"].obj()["result"] == "win") }
        outcomeApplied = true; save()
        return mapOf("applied" to true, "results" to results)
    }

    // ---------------------------------------------------------------- capture

    private fun capture(a: Map<String, Any?>): Any {
        val s = dex.species(a["id"].int()) ?: error("Unknown Pokemon ${a["id"]}")
        val r = roster.capture(dex, s.id, a["level"].intOrNull())
        save()
        return mapOf(
            "uid" to r.pokemon.uid, "name" to s.displayName, "level" to r.pokemon.level, "toTeam" to r.toTeam,
            "teamCount" to roster.team.size, "teamSize" to roster.teamSize, "caught" to roster.base.size,
            "captureLevel" to roster.captureLevel,
        )
    }
}
