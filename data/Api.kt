package pokedice.data

import pokedice.core.*

/**
 * The single entry point the UI talks to: call(method, jsonArgs) -> jsonResult.
 * The Android app wires this to a WebView JavaScript bridge; the desktop preview wires it to HTTP.
 * Either way the screens run on exactly this logic.
 *
 * Every reply is {"ok":true,"data":...} or {"ok":false,"error":"..."}.
 */
class Api(private val dex: Pokedex, private val store: Store, teamSize: Int = 6, private val shop: Shop = Shop.EMPTY, private val quest: QuestData = QuestData.EMPTY) {

    /** Where the roster is saved (a file on the phone). */
    interface Store {
        fun load(): String?
        fun save(text: String)
        /** Called with the old text when a saved file can't be read, so the next save can't silently wipe it. */
        fun backup(text: String) {}
    }

    private val loaded: String? = store.load()
    val roster: Roster = loaded?.let { text ->
        runCatching { Roster.fromJson(text, teamSize) }.onFailure { runCatching { store.backup(text) } }.getOrNull()
    } ?: Roster(teamSize)
    val wallet: Wallet = loaded?.let { text -> runCatching { Wallet.fromJson(Json.parse(text).obj()["wallet"]?.obj()) }.getOrNull() } ?: Wallet()

    init { roster.base.forEach { it.setBigHp(dex.bigHp(it.speciesId)) } }
    val questLog: QuestLog = loaded?.let { text -> runCatching { QuestLog.fromJson(Json.parse(text).obj()["quest"]) }.getOrNull() } ?: QuestLog()
    /** The Gym/Elite Four/Champion fight in progress, if any. */
    private class QuestRun(val region: String, val trainer: String, val level: Int, val size: Int)
    private var questRun: QuestRun? = null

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
        "bState" -> link.state().let { st -> st + mapOf("applied" to outcomeApplied, "formOptions" to battleFormOptions(st),
            "quest" to questRun?.let { q -> mapOf("region" to q.region, "trainer" to q.trainer) }) }
        "bForm" -> battleForm(a)
        "bLead" -> { link.lead(a["idx"].int()); true }
        "bAct" -> { link.act(a["kind"].str(), a["n"].int()); true }
        "bLeave" -> { link.close(); questRun = null; true }
        "questRegions" -> questRegions()
        "questRegion" -> questRegionView(a["id"].str())
        "questFight" -> questFight(a)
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
        "wallet" -> walletView()
        "shop" -> shopView(a)
        "buy" -> buy(a)
        "sell" -> sell(a)
        "useItem" -> useItem(a)
        "npcResult" -> npcResult(a)
        "moneyAdjust" -> { wallet.money += (a["amount"] as Number).toLong(); save(); walletView() }
        "setting" -> { a["tmNeedsItem"]?.let { wallet.tmNeedsItem = it == true }; save(); walletView() }
        "forms" -> formsFor(mine(a))
        "formChange" -> formChange(a)
        else -> error("Unknown method '$method'")
    }

    private val dice: Dice = RandomDice()
    private val info = EvolutionInfo(dex)
    private var enc: Encounter? = store.load()?.let { runCatching { Encounter.fromJson(Json.parse(it).obj()["encounter"].obj()) }.getOrNull() }

    /** Roster JSON plus the open Random Pokemon list, so neither is lost if the app is closed. */
    private fun save() {
        val m = LinkedHashMap(Json.parse(roster.toJson()).obj())
        enc?.let { m["encounter"] = it.toJson() }
        m["wallet"] = wallet.toJson()
        m["quest"] = questLog.toJson()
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
            "bigHp" to dex.bigHp(s.id), "heightM" to s.heightDm / 10.0, "weightKg" to s.weightHg / 10.0,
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
        "clodsire" to "wooper-paldea",
    )
    private val formByName: Map<String, Species> by lazy { dex.forms.associateBy { it.name } }
    private val speciesByName: Map<String, Species> by lazy { dex.species.associateBy { it.name } }

    private data class EvoOpt(val to: Species, val level: Int?, val item: String?, val cond: String?)

    /**
     * What a Pokemon can evolve into, from the evolution edges (level, item, condition). A plain species gets its
     * ordinary evolutions; a regional form gets only its own (Alolan Rattata -> Alolan Raticate, Galarian Meowth ->
     * Perrserker). Without edge data (tests, old installs) the older level-only rules are used.
     */
    private fun evolutionOptions(id: Int): List<EvoOpt> {
        if (shop.edges.isEmpty()) return legacyOptions(id)
        val cur = dex.species(id) ?: return emptyList()
        if (cur.isForm && cur.formKind != "regional" && cur.formKind != "other") return emptyList()
        val out = mutableListOf<EvoOpt>()
        fun add(e: EvoEdge) {
            val t = dex.species(e.to) ?: return
            if (out.any { it.to.id == t.id }) return
            out += EvoOpt(t, e.level, e.item, e.cond ?: if (e.level == null && e.item == null) "special condition" else null)
        }
        shop.edges.filter { it.from == id }.forEach { add(it) }
        if (!cur.isForm) {
            for (e in shop.edges) {
                if (e.from != null) continue
                val t = dex.species(e.to) ?: continue
                val parent = (if (t.isForm) dex.species(t.speciesId) else t)?.evolvesFromId
                if (parent == id) add(e)
            }
            for (c in children[id].orEmpty()) {
                if (c.name in regionalVia || shop.edges.any { it.to == c.id }) continue
                out += EvoOpt(c, c.evolvesAtLevel, null, if (c.evolvesAtLevel == null) "special condition" else null)
            }
        } else if (cur.region.isNotEmpty()) {
            for (child in dex.species.filter { it.evolvesFromId == cur.speciesId && it.name !in regionalVia }) {
                val f = dex.formsOf(child.id).firstOrNull { it.formKind == cur.formKind && it.region == cur.region } ?: continue
                if (out.none { it.to.id == f.id }) out += EvoOpt(f, child.evolvesAtLevel, null, null)
            }
        }
        return out
    }

    private fun legacyOptions(id: Int): List<EvoOpt> {
        val cur = dex.species(id) ?: return emptyList()
        fun opt(t: Species, lv: Int?) = EvoOpt(t, lv, null, if (lv == null) "special condition" else null)
        if (!cur.isForm) {
            return dex.species.filter { it.evolvesFromId == id && it.name !in regionalVia }.map { opt(it, it.evolvesAtLevel) }
        }
        if (cur.formKind != "regional" && cur.formKind != "other") return emptyList()
        val special = regionalVia.filter { (_, form) -> formByName[form]?.id == cur.id }
            .mapNotNull { speciesByName[it.key] }.map { opt(it, it.evolvesAtLevel) }
        val sameRegion = if (cur.region.isEmpty()) emptyList() else
            dex.species.filter { it.evolvesFromId == cur.speciesId && it.name !in regionalVia }.mapNotNull { child ->
                dex.formsOf(child.id).firstOrNull { it.formKind == cur.formKind && it.region == cur.region }?.let { opt(it, child.evolvesAtLevel) }
            }
        return special + sameRegion
    }

    /** "Lv 28 + Soul Stone" style text for how [toId] is reached, or null when unknown. */
    private fun howText(toId: Int): String? {
        val es = shop.edges.filter { it.to == toId }
        if (es.isEmpty()) return null
        return es.joinToString(" or ") { e ->
            listOfNotNull(e.level?.let { "Lv $it" }, e.item?.let { shop.name(it) }, e.cond).joinToString(" + ")
        }.ifBlank { null }
    }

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
            val variants = dex.formsOf(cur.id).map { formChip(it) + mapOf("how" to howText(it.id)) }
            nodes += mapOf("id" to cur.id, "n" to cur.displayName, "t" to cur.types.map { it.name.lowercase() }, "from" to cur.evolvesFromId, "lvl" to cur.evolvesAtLevel,
                "variants" to variants, "via" to via?.id, "viaName" to via?.displayName, "art" to cur.artFlags, "how" to howText(cur.id))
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
        val s = dex.species(p.looks) ?: dex.species(p.speciesId)
        return mapOf(
            "uid" to p.uid, "id" to p.looks, "base" to p.speciesId, "form" to p.form, "n" to p.fullName(dex), "species" to (s?.displayName ?: "?"),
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
                val tm = tmNeed(p, o.entry.moveId, s)
                moveBrief(o.entry.moveId)?.plus(mapOf("method" to methodName(o.entry.method), "lvReq" to o.entry.level,
                    "ok" to (o.available && (tm == null || wallet.count(tm.id) > 0)), "lvOk" to (p.level >= o.entry.level),
                    "tm" to tm?.name, "hasTm" to (tm?.let { wallet.count(it.id) > 0 })))
            },
            "evolutions" to evolutionOptions(p.speciesId).map { o ->
                val owned = o.item?.let { wallet.count(it) > 0 } ?: true
                mapOf("id" to o.to.id, "n" to o.to.displayName, "t" to o.to.types.map { it.name.lowercase() }, "lvl" to o.level,
                    "item" to o.item?.let { shop.name(it) }, "hasItem" to owned, "cond" to o.cond,
                    "ok" to ((o.level?.let { p.level >= it } ?: true) && owned))
            },
            "forms" to formsFor(p),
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

    /** Evolves one of the player's Pokemon. Needs the level, the item (which is used up) and, for conditions the app can't see, [conditionMet]. */
    private fun evolve(a: Map<String, Any?>): Any {
        val p = mine(a)
        val to = dex.species(a["to"].int()) ?: error("Unknown Pokemon.")
        val o = evolutionOptions(p.speciesId).firstOrNull { it.to.id == to.id } ?: error("That isn't an evolution of this Pokemon.")
        check(p.form == 0) { "Change back from its special form before evolving." }
        o.level?.let { require(p.level >= it) { "${to.displayName} needs level $it (this Pokemon is level ${p.level})." } }
        o.item?.let { require(wallet.count(it) > 0) { "${to.displayName} needs a ${shop.name(it)} (buy one in Poke'Mart)." } }
        o.cond?.let { require(a["conditionMet"] == true) { "Confirm the condition was met: $it." } }
        o.item?.let { wallet.remove(it) }
        p.evolveTo(to.id)
        p.setBigHp(dex.bigHp(to.id))
        save(); return pokemonDetail(p)
    }

    /** [conditionMet] = the player confirms the TM/tutor/egg requirement was met at the table. */
    private fun learnMove(a: Map<String, Any?>): Any {
        val p = mine(a)
        val s = dex.species(p.speciesId) ?: error("Unknown species")
        val unlocked = if (a["conditionMet"] == true) LearnMethod.values().toSet() else emptySet()
        tmNeed(p, a["move"].int(), s)?.let { require(wallet.count(it.id) > 0) { "You need the ${it.name} in your bag (buy it in Poke'Mart)." } }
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

    // ---------------------------------------------------------------- money, shop, bag

    private fun stage3Owned(): Int = roster.base.count { info.isThird(dex.species(it.speciesId)?.speciesId ?: it.speciesId) }

    /** Why the Mega Stone shelf is closed, or null when it is open. */
    private fun megaLock(): String? {
        val n = stage3Owned()
        val parts = mutableListOf<String>()
        if (n < Economy.MEGA_UNLOCK_STAGE3) parts += "own ${Economy.MEGA_UNLOCK_STAGE3} fully evolved Stage-3 Pokemon ($n so far)"
        if (wallet.wins < Economy.MEGA_UNLOCK_WINS) parts += "win ${Economy.MEGA_UNLOCK_WINS} battles (${wallet.wins} so far)"
        return if (parts.isEmpty()) null else "Locked: " + parts.joinToString(" and ")
    }

    private fun isMegaShelf(i: Item) = i.kind == "mega" || i.category == "Mega access"

    private fun walletView(): Map<String, Any?> = mapOf(
        "money" to wallet.money, "wins" to wallet.wins, "tmNeedsItem" to wallet.tmNeedsItem,
        "stage3" to stage3Owned(), "megaLock" to megaLock(), "npcs" to wallet.npcs.size,
        "bag" to wallet.bag.entries.mapNotNull { (id, n) ->
            shop.item(id)?.let { mapOf("id" to id, "n" to it.name, "qty" to n, "c" to it.category, "k" to it.kind, "sell" to it.sellPrice, "sellable" to it.sellable) }
        }.sortedWith(compareBy({ it["c"] as String }, { it["n"] as String })),
        "trainers" to Economy.TRAINERS.map { mapOf("n" to it.first, "base" to it.second) },
        "teamPercent" to Economy.teamPercent(roster.team.size),
    )

    private fun shopView(a: Map<String, Any?>): Any {
        val cat = a["cat"] as String?
        val q = (a["q"] as String?).orEmpty().trim().lowercase()
        val lock = megaLock()
        val cats = shop.items.map { it.category }.distinct()
        val items = shop.items.filter { (cat.isNullOrEmpty() || it.category == cat) && (q.isEmpty() || it.name.lowercase().contains(q)) }.take(250).map { i ->
            val locked = if (isMegaShelf(i)) lock else null
            val owned = wallet.count(i.id)
            val why = when {
                locked != null -> locked
                i.unique && owned > 0 -> "Already owned"
                i.price > wallet.money -> "Not enough money"
                else -> null
            }
            mapOf("id" to i.id, "n" to i.name, "c" to i.category, "k" to i.kind, "p" to i.price, "sell" to i.sellPrice, "sellable" to i.sellable,
                "owned" to owned, "canBuy" to (why == null), "why" to why, "locked" to (locked != null))
        }
        return mapOf("cats" to cats, "items" to items, "money" to wallet.money, "megaLock" to lock)
    }

    private fun itemArg(a: Map<String, Any?>): Pair<Item, Int> {
        val i = shop.item(a["id"].str()) ?: error("Unknown item.")
        val qty = a["qty"].intOrNull() ?: 1
        require(qty in 1..99) { "Quantity must be 1 to 99." }
        return i to qty
    }

    /** A purchase may never push the balance below zero (even though fights can). */
    private fun buy(a: Map<String, Any?>): Any {
        val (i, qty) = itemArg(a)
        if (isMegaShelf(i)) megaLock()?.let { error(it) }
        if (i.unique) { require(qty == 1) { "You only need one ${i.name}." }; require(wallet.count(i.id) == 0) { "You already own ${i.name}." } }
        val total = i.price * qty
        require(total <= wallet.money) { "Not enough money: ${i.name} x$qty costs \u20bd$total and you have \u20bd${wallet.money}." }
        wallet.money -= total
        wallet.add(i.id, qty)
        save(); return walletView()
    }

    private fun sell(a: Map<String, Any?>): Any {
        val (i, qty) = itemArg(a)
        require(i.sellable) { "${i.name} can't be sold." }
        require(wallet.count(i.id) >= qty) { "You only have ${wallet.count(i.id)} ${i.name}." }
        wallet.remove(i.id, qty)
        wallet.money += i.sellPrice * qty
        save(); return walletView()
    }

    /** Using a consumable just removes it from the bag; the effect is applied by hand at the table. */
    private fun useItem(a: Map<String, Any?>): Any {
        val (i, qty) = itemArg(a)
        require(i.kind in setOf("ball", "heal", "status", "battle", "vitamin", "berry", "held", "other")) { "${i.name} isn't used up this way." }
        require(wallet.remove(i.id, qty)) { "You don't have ${i.name}." }
        save(); return walletView() + mapOf("used" to i.name)
    }

    /** NPC fight result: the winner of a first fight gets base x level x team modifier, repeats 20%; a loss costs the penalty. */
    private fun npcResult(a: Map<String, Any?>): Any {
        val team = roster.team
        require(team.isNotEmpty()) { "Your team is empty." }
        val level = a["level"].intOrNull() ?: team.maxOf { it.level }
        val size = a["size"].intOrNull() ?: team.size
        val win = a["win"] == true
        if (!win) {
            val pay = Economy.penalty(level, size)
            wallet.money -= pay
            save(); return mapOf("win" to false, "amount" to -pay, "balance" to wallet.money)
        }
        val base = a["base"].int()
        require(base > 0) { "Pick a trainer type." }
        val key = wallet.npcKey((a["name"] as String?).orEmpty())
        require(key.isNotEmpty()) { "Give the trainer a name so repeat fights can be recognised." }
        val repeat = (wallet.npcs[key] ?: 0) > 0
        val bonus = ((a["bonus"] as Number?)?.toLong() ?: 0L).coerceAtLeast(0)
        val amount = Economy.reward(base, level, size, repeat) + bonus
        wallet.money += amount
        wallet.wins++
        wallet.npcs[key] = (wallet.npcs[key] ?: 0) + 1
        save(); return mapOf("win" to true, "amount" to amount, "repeat" to repeat, "balance" to wallet.money, "wins" to wallet.wins)
    }

    /** The TM item this move needs right now (level 40 TM moves), or null when none applies. */
    private fun tmNeed(p: CaughtPokemon, moveId: Int, s: Species): Item? {
        if (!wallet.tmNeedsItem) return null
        val tm = shop.tmFor(moveId) ?: return null
        val es = s.learnset.filter { it.moveId == moveId }
        if (es.none { it.method == LearnMethod.MACHINE }) return null
        if (es.any { it.method == LearnMethod.LEVEL_UP && p.level >= it.level }) return null
        return tm
    }

    // ---------------------------------------------------------------- form changes (Mega Evolution etc.)

    private fun formsFor(p: CaughtPokemon): Map<String, Any?> {
        val options = mutableListOf<Map<String, Any?>>()
        fun add(f: Species, kind: String, items: List<String>, ok: Boolean, why: String?) {
            options += mapOf("id" to f.id, "n" to f.displayName, "kind" to kind, "items" to items.map { shop.name(it) }, "ok" to ok, "why" to why,
                "t" to f.types.map { it.name.lowercase() })
        }
        if (p.form == 0) {
            val inUse = { formId: Int -> roster.base.count { it.form == formId } }
            val megas = shop.mega.filter { it.speciesId == p.speciesId }
            for (m in megas) {
                val f = dex.species(m.formId) ?: continue
                val why = when {
                    wallet.count(FormChanges.MEGA_RING) == 0 -> "Needs the Mega Ring"
                    wallet.count(m.itemId) == 0 -> "Needs ${shop.name(m.itemId)}"
                    inUse(m.formId) >= wallet.count(m.itemId) -> "${shop.name(m.itemId)} is already on another Pokemon"
                    else -> null
                }
                add(f, "mega", listOf(FormChanges.MEGA_RING, m.itemId), why == null, why)
            }
            val dragonAscent = dex.moves.values.firstOrNull { it.name == "dragon-ascent" }?.id
            formByName[FormChanges.RAYQUAZA]?.takeIf { it.speciesId == p.speciesId && megas.isEmpty() }?.let { f ->
                val knows = dragonAscent != null && dragonAscent in p.known
                add(f, "mega", emptyList(), knows, if (knows) null else "Needs to know Dragon Ascent")
            }
            for (g in dex.formsOf(p.speciesId).filter { it.formKind == "gmax" }) {
                val has = wallet.count("dynamax-band") > 0
                add(g, "gmax", listOf("dynamax-band"), has, if (has) null else "Needs the Dynamax Band")
            }
            for (r in FormChanges.RULES) {
                val f = formByName[r.form]?.takeIf { it.speciesId == p.speciesId } ?: continue
                val fuse = r.fuse?.let { speciesByName[it] }
                val why = when {
                    wallet.count(r.item) == 0 -> "Needs ${shop.name(r.item)}"
                    fuse != null && roster.base.none { it.speciesId == fuse.id } -> "Needs ${fuse.displayName} in your collection"
                    else -> null
                }
                add(f, if (r.temporary) "primal" else "form", listOf(r.item), why == null, why)
            }
        }
        val cur = if (p.form != 0) dex.species(p.form)?.displayName else null
        return mapOf("current" to cur, "currentId" to p.form, "options" to options)
    }

    /** Forms my active Pokemon could take right now in the battle (once per match, free action). */
    private fun battleFormOptions(st: Map<String, Any?>): List<Any?> {
        val v = (st["view"] as? Map<*, *>) ?: return emptyList()
        if (v["phase"] != "pick" || v["formUsed"] == true || v["picked"] == true) return emptyList()
        val team = v["team"] as? List<*> ?: return emptyList()
        val me = team.getOrNull((v["active"] as? Number)?.toInt() ?: return emptyList()) as? Map<*, *> ?: return emptyList()
        if (me["fainted"] == true || ((me["form"] as? Number)?.toInt() ?: 0) != 0) return emptyList()
        val p = roster.find(me["uid"] as? String ?: return emptyList()) ?: return emptyList()
        if (p.form != 0) return emptyList()
        @Suppress("UNCHECKED_CAST")
        return formsFor(p)["options"] as List<Any?>
    }

    private fun battleForm(a: Map<String, Any?>): Any {
        val to = a["to"].int()
        val opt = battleFormOptions(link.state()).map { it.obj() }.firstOrNull { it["id"] == to } ?: error("That form change isn't available right now.")
        require(opt["ok"] == true) { (opt["why"] as String?) ?: "Requirements not met." }
        link.form(to)
        return true
    }

    private fun formChange(a: Map<String, Any?>): Any {
        val p = mine(a)
        val to = a["to"].int()
        if (to == 0) { p.changeForm(0) } else {
            check(p.form == 0) { "Change back first." }
            @Suppress("UNCHECKED_CAST")
            val opt = (formsFor(p)["options"] as List<Map<String, Any?>>).firstOrNull { it["id"] == to } ?: error("That form isn't available for this Pokemon.")
            require(opt["ok"] == true) { (opt["why"] as String?) ?: "Requirements not met." }
            p.changeForm(to)
        }
        save(); return pokemonDetail(p)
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
        outcomeApplied = false; questRun = null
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
        val view = st["view"].obj()
        var money = 0L
        var questResult: Map<String, Any?>? = null
        val qr = questRun
        if (st["role"] == "solo" && qr != null) {
            val found = quest.region(qr.region)?.ladder?.firstOrNull { it.second.id == qr.trainer }
            if (found != null) {
                val (tier, tr) = found
                val res = view["result"]
                val first = !questLog.has(qr.region, tr.id)
                when (res) {
                    "win" -> {
                        money = Economy.reward(tier.base, qr.level, qr.size, !first)
                        questLog.done += questLog.key(qr.region, tr.id)
                    }
                    "loss" -> money = -Economy.penalty(qr.level, qr.size)
                }
                wallet.money += money
                questResult = mapOf("win" to (res == "win"), "name" to tr.name, "badge" to tr.badge, "first" to (first && res == "win"),
                    "repeat" to (!first), "kind" to tier.kind, "region" to qr.region, "regionDone" to regionDone(qr.region))
            }
            questRun = null
        }
        if (st["role"] != "solo") {
            money = (view["money"] as Number?)?.toLong() ?: 0L
            wallet.money += money
        }
        // Every won battle counts toward the victory total, wild ones included (wild battles pay no money).
        if (view["result"] == "win") wallet.wins++
        // Mega Evolution and Primal Reversion only last for the battle.
        roster.base.forEach { if (it.form != 0 && dex.species(it.form)?.formKind in setOf("mega", "primal", "gmax")) it.changeForm(0) }
        if (st["role"] == "solo" && qr == null) enc?.let { e -> if (e.phase == Encounter.Phase.CHOSEN) e.fought(st["view"].obj()["result"] == "win") }
        outcomeApplied = true; save()
        return mapOf("applied" to true, "results" to results, "money" to money, "balance" to wallet.money, "wins" to wallet.wins, "quest" to questResult)
    }

    // ---------------------------------------------------------------- quest: regions, gyms, Elite Four, champions

    private fun regionDone(id: String): Boolean = quest.region(id)?.ladder?.all { questLog.has(id, it.second.id) } == true

    private fun questRegions(): Any = mapOf("regions" to quest.regions.map { r ->
        val lad = r.ladder
        val gyms = r.tiers.firstOrNull { it.kind == "gym" }?.trainers.orEmpty()
        mapOf("id" to r.id, "name" to r.name, "games" to r.games, "total" to lad.size, "done" to lad.count { questLog.has(r.id, it.second.id) },
            "badges" to gyms.count { questLog.has(r.id, it.id) }, "gyms" to gyms.size, "champion" to regionDone(r.id),
            "img" to lad.last().second.img, "icon" to (lad.last().second.team.firstOrNull() ?: 0))
    })

    /** The level and lineup the trainer [step] (0-based position on the region ladder) brings. */
    private fun questLineup(r: QuestRegion, step: Int, tier: QuestTier, tr: QuestTrainer): List<Pair<Int, Int>> {
        val base = Quest.trainerLevel(r.order, step, tier.kind)
        return tr.team.zip(Quest.levels(base, tr.team.size)).map { (id, lv) -> fitSpecies(id, lv) to lv }
    }

    /** Evolves a lineup member by level so that e.g. a Lv 40 trainer doesn't field an unevolved Geodude. */
    private fun fitSpecies(id: Int, level: Int): Int {
        var cur = id
        repeat(2) {
            val s = dex.species(cur) ?: return cur
            val next = shop.edges.firstOrNull { e ->
                val t = dex.species(e.to)
                e.item == null && e.cond == null && e.level != null && level >= e.level && t != null &&
                    (e.from == cur || (e.from == null && !s.isForm && (if (t.isForm) dex.species(t.speciesId) else t)?.evolvesFromId == cur))
            }
            cur = next?.to ?: return cur
        }
        return cur
    }

    private fun trainerView(r: QuestRegion, tier: QuestTier, tr: QuestTrainer, myLv: Int): Map<String, Any?> {
        val lad = r.ladder
        val step = lad.indexOfFirst { it.second.id == tr.id }
        val done = questLog.has(r.id, tr.id)
        val unlocked = lad.take(step).all { questLog.has(r.id, it.second.id) }
        val line = questLineup(r, step, tier, tr)
        val team: List<Map<String, Any?>> = line.map { (sid, lv) ->
            val sp = dex.species(sid)
            mapOf("id" to sid, "n" to (sp?.displayName ?: "?"), "lv" to lv, "t" to (sp?.types?.map { it.name.lowercase() } ?: emptyList<String>()))
        }
        return mapOf(
            "id" to tr.id, "name" to tr.name, "title" to tr.title, "type" to tr.type, "badge" to tr.badge, "img" to tr.img, "bio" to tr.bio,
            "done" to done, "locked" to !unlocked, "step" to step + 1, "kind" to tier.kind,
            "why" to if (unlocked) null else lockReason(r, step),
            "avgLv" to line.map { it.second }.average().toInt(), "aceLv" to line.maxOf { it.second },
            "reward" to Economy.reward(tier.base, myLv, roster.team.size.coerceAtLeast(1), done),
            "team" to team,
        )
    }

    private fun questRegionView(id: String): Any {
        val r = quest.region(id) ?: error("Unknown region.")
        val myLv = roster.team.maxOfOrNull { it.level } ?: 1
        val tiers: List<Map<String, Any?>> = r.tiers.map { t ->
            mapOf("id" to t.id, "name" to t.name, "kind" to t.kind, "trainers" to t.trainers.map { trainerView(r, t, it, myLv) })
        }
        val lad = r.ladder
        return mapOf("id" to r.id, "name" to r.name, "games" to r.games, "tiers" to tiers, "total" to lad.size,
            "done" to lad.count { questLog.has(id, it.second.id) })
    }

    private fun lockReason(r: QuestRegion, step: Int): String {
        val lad = r.ladder
        val (tier, tr) = lad[step]
        val prev = lad[step - 1]
        return when {
            tier.kind == "champion" -> "Beat the Elite Four first"
            tier.kind == "elite" && prev.first.kind != "elite" -> "Beat all the ${prev.first.name.lowercase()} first"
            else -> "Beat ${prev.second.name} first"
        }
    }

    /** Starts a battle against a Gym Leader / Elite Four member / Champion. Manual (you choose their move) unless [auto]. */
    private fun questFight(a: Map<String, Any?>): Any {
        val r = quest.region(a["region"].str()) ?: error("Unknown region.")
        val lad = r.ladder
        val step = lad.indexOfFirst { it.second.id == a["trainer"].str() }
        require(step >= 0) { "Unknown trainer." }
        val (tier, tr) = lad[step]
        require(lad.take(step).all { questLog.has(r.id, it.second.id) }) { lockReason(r, step) + "." }
        checkTeam()
        val foe = Roster(6)
        for ((sid, lv) in questLineup(r, step, tier, tr)) foe.capture(dex, sid, lv)
        outcomeApplied = false
        questRun = QuestRun(r.id, tr.id, roster.team.maxOf { it.level }, roster.team.size)
        link.solo(playerName(a), roster.team.map { it.toJson() }, tr.name, foe.team.map { it.toJson() }, a["auto"] == true)
        return true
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
