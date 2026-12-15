package pokedice.data

import pokedice.core.*
import java.util.UUID

enum class SlotResult { OK, LOCKED_SLOT, NOT_KNOWN }
enum class LearnResult { LEARNED, ALREADY_KNOWN, NOT_IN_LEARNSET, LEVEL_TOO_LOW, CONDITION_NOT_MET }

/** A move a Pokemon could learn; [available] says whether its requirement is met right now. */
data class LearnOption(val entry: LearnEntry, val available: Boolean)
data class GainResult(val levelsGained: Int, val newMoves: List<Int>)

/**
 * One individual Pokemon the player caught. Two of the same species are completely separate
 * (own uid, level, EXP, HP, moves). Move slots are 1..6: slot 1 is always nil, slots 2..6 hold a
 * known move (0 = empty), and the slot number sets the attack strength (see BattleMath.SLOT_VALUES).
 */
class CaughtPokemon(
    val uid: String,
    speciesId: Int,
    level: Int = 1,
    exp: Int = 0,
    hp: Int? = null,
    var nickname: String? = null,
    val known: MutableList<Int> = mutableListOf(),
    val slots: IntArray = IntArray(SLOT_COUNT),
    form: Int = 0,
    bigHp: Boolean = false,
) {
    companion object {
        const val SLOT_COUNT = 6
        val ASSIGNABLE_SLOTS = 2..6

        fun fromJson(o: Map<String, Any?>) = CaughtPokemon(
            uid = o["uid"].str(), speciesId = o["sp"].int(), level = o["lv"].int(), exp = o["xp"].int(), hp = o["hp"].int(),
            nickname = o["nick"] as String?,
            known = o["known"].list().map { it.int() }.toMutableList(),
            slots = o["slots"].list().map { it.int() }.toIntArray(),
            form = o["form"].intOrNull() ?: 0, bigHp = o["big"] == true,
        )
    }

    /** Which species this is. Changes when it evolves. */
    var speciesId: Int = speciesId; private set

    /** Turns it into [target] (an evolution). Level, EXP, nickname, known moves and slots all stay. */
    fun evolveTo(target: Int) { speciesId = target; form = 0 }

    /**
     * An alternate form it is wearing right now (Mega Charizard X, Primal Groudon, Kyurem Black...), or 0.
     * [speciesId] stays the real Pokemon; only its look and types change.
     */
    var form: Int = form; private set
    /** Legendary / mythical / Ultra Beast: max HP starts at 600 instead of 400. */
    var bigHp: Boolean = bigHp; private set
    /** The id whose picture and types it currently shows. */
    val looks: Int get() = if (form != 0) form else speciesId

    init { require(slots.size == SLOT_COUNT); slots[0] = 0 }

    var level: Int = level.coerceIn(1, BattleMath.MAX_LEVEL); private set
    var exp: Int = exp; private set
    val maxHp: Int get() = BattleMath.maxHpForLevel(level, bigHp) + if (form != 0) BattleMath.FORM_HP_BONUS else 0
    var hp: Int = (hp ?: maxHp).coerceIn(0, maxHp); private set

    /** Puts on (or takes off, with 0) an alternate form. Wearing one adds 100 max HP, and 100 current HP when it goes on. */
    fun changeForm(f: Int) {
        val was = form != 0
        form = f
        if (!was && f != 0 && hp > 0) hp += BattleMath.FORM_HP_BONUS
        hp = hp.coerceIn(0, maxHp)
    }

    /** Switches between the 400 and 600 HP curves, keeping the same amount of missing HP. */
    fun setBigHp(b: Boolean) {
        if (b == bigHp) return
        val before = maxHp
        bigHp = b
        hp = if (hp > 0) (hp + maxHp - before).coerceIn(0, maxHp) else 0
    }
    val expToNext: Int get() = if (level >= BattleMath.MAX_LEVEL) 0 else BattleMath.expToNext(level)

    fun setHp(value: Int) { hp = value.coerceIn(0, maxHp) }
    fun fullHeal() { hp = maxHp }

    // ---------------------------------------------------------------- move slots

    /** Move id in a slot, or 0 for nil/empty. */
    fun slotMoveId(slot: Int): Int = if (slot in 1..SLOT_COUNT) slots[slot - 1] else 0

    /** Puts a known move in slot 2..6. A move can sit in only one slot, so it leaves its old slot. */
    fun assign(slot: Int, moveId: Int): SlotResult {
        if (slot !in ASSIGNABLE_SLOTS) return SlotResult.LOCKED_SLOT
        if (moveId !in known) return SlotResult.NOT_KNOWN
        for (i in slots.indices) if (slots[i] == moveId) slots[i] = 0
        slots[slot - 1] = moveId
        return SlotResult.OK
    }

    fun clearSlot(slot: Int): SlotResult {
        if (slot !in ASSIGNABLE_SLOTS) return SlotResult.LOCKED_SLOT
        slots[slot - 1] = 0
        return SlotResult.OK
    }

    fun swapSlots(a: Int, b: Int): SlotResult {
        if (a !in ASSIGNABLE_SLOTS || b !in ASSIGNABLE_SLOTS) return SlotResult.LOCKED_SLOT
        val t = slots[a - 1]; slots[a - 1] = slots[b - 1]; slots[b - 1] = t
        return SlotResult.OK
    }

    /** Default loadout: the five most recently learned moves in slots 2..6. The player can rearrange freely. */
    fun autoAssign() {
        for (s in ASSIGNABLE_SLOTS) slots[s - 1] = 0
        known.takeLast(ASSIGNABLE_SLOTS.count()).forEachIndexed { i, id -> slots[ASSIGNABLE_SLOTS.first + i - 1] = id }
    }

    // ---------------------------------------------------------------- learning

    /**
     * Moves from the learnset this Pokemon doesn't know yet. Every move has an unlock level; LEVEL_UP moves
     * are available once it is reached (TM moves unlock at level 40 for every Pokemon); egg and tutor moves
     * also need their condition in [unlocked].
     */
    fun learnOptions(species: Species, unlocked: Set<LearnMethod> = emptySet()): List<LearnOption> =
        species.learnset.filter { it.moveId !in known }
            .groupBy { it.moveId }
            .map { (_, entries) ->
                val e = entries.firstOrNull { it.method == LearnMethod.LEVEL_UP } ?: entries.first()
                LearnOption(e, available = isAvailable(e, unlocked))
            }
            .sortedWith(compareBy({ !it.available }, { it.entry.method != LearnMethod.LEVEL_UP }, { it.entry.level }, { it.entry.moveId }))

    private fun requiredLevel(e: LearnEntry) = if (e.method == LearnMethod.MACHINE) maxOf(e.level, PokedexLoader.TM_LEVEL) else e.level

    private fun isAvailable(e: LearnEntry, unlocked: Set<LearnMethod>) =
        when (e.method) {
            LearnMethod.LEVEL_UP -> level >= e.level
            LearnMethod.MACHINE -> level >= requiredLevel(e)   // every TM move: level 40, no other condition
            else -> level >= e.level && e.method in unlocked
        }

    fun learn(moveId: Int, species: Species, unlocked: Set<LearnMethod> = emptySet()): LearnResult {
        if (moveId in known) return LearnResult.ALREADY_KNOWN
        val entries = species.learnset.filter { it.moveId == moveId }
        if (entries.isEmpty()) return LearnResult.NOT_IN_LEARNSET
        if (entries.any { isAvailable(it, unlocked) }) { known += moveId; return LearnResult.LEARNED }
        if (entries.all { level < requiredLevel(it) }) return LearnResult.LEVEL_TOO_LOW
        return LearnResult.CONDITION_NOT_MET
    }

    /** Forgets a move (also clears it from its slot). */
    fun forget(moveId: Int) {
        known.remove(moveId)
        for (i in slots.indices) if (slots[i] == moveId) slots[i] = 0
    }

    // ---------------------------------------------------------------- experience

    /** Adds EXP, levels up as needed. HP grows with max HP; newly reached level-up moves are learned. */
    fun gainExp(amount: Int, dex: Pokedex): GainResult {
        val oldLevel = level
        val oldMax = maxHp
        val (lv, e, up) = BattleMath.applyExp(level, exp, amount)
        level = lv; exp = e
        if (up > 0) hp = (hp + (maxHp - oldMax)).coerceIn(0, maxHp)
        val fresh = dex.species(speciesId)?.learnset.orEmpty()
            .filter { it.method == LearnMethod.LEVEL_UP && it.level in (oldLevel + 1)..lv && it.moveId !in known }
            .sortedBy { it.level }.map { it.moveId }.distinct()
        known += fresh
        return GainResult(up, fresh)
    }

    // ---------------------------------------------------------------- save / load

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "uid" to uid, "sp" to speciesId, "lv" to level, "xp" to exp, "hp" to hp,
        "nick" to nickname, "known" to known.toList(), "slots" to slots.toList(), "form" to form, "big" to bigHp,
    )

    fun fullName(dex: Pokedex): String = nickname ?: dex.species(looks)?.displayName ?: dex.species(speciesId)?.displayName ?: "#$speciesId"
}

data class CaptureResult(val pokemon: CaughtPokemon, val toTeam: Boolean)

/**
 * Everything the player has caught. [base] lists every caught Pokemon (team members included, as the
 * game sheet describes it); [team] is the ordered subset of up to [teamSize] that goes into battle.
 */
class Roster(
    val teamSize: Int = 6,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val caught = mutableListOf<CaughtPokemon>()
    private val teamIds = mutableListOf<String>()

    /**
     * The capture level picker's value: starts at 1 and remembers the last level used, so catching
     * several Pokemon of the same level doesn't need re-picking. Always within 1..100.
     */
    var captureLevel: Int = 1; private set
    fun setCaptureLevel(level: Int) { captureLevel = level.coerceIn(1, BattleMath.MAX_LEVEL) }

    val base: List<CaughtPokemon> get() = caught.toList()
    val team: List<CaughtPokemon> get() = teamIds.mapNotNull { id -> caught.firstOrNull { it.uid == id } }
    /** Caught Pokemon that are not currently on the team. */
    val storage: List<CaughtPokemon> get() = caught.filter { it.uid !in teamIds }

    fun find(uid: String): CaughtPokemon? = caught.firstOrNull { it.uid == uid }
    fun isOnTeam(uid: String): Boolean = uid in teamIds

    /** Catches a new individual (duplicates are fine). It joins the team if there is room, else just the base. */
    fun capture(dex: Pokedex, speciesId: Int, level: Int? = null): CaptureResult {
        requireNotNull(dex.species(speciesId)) { "Unknown species $speciesId" }
        setCaptureLevel(level ?: captureLevel)
        val p = CaughtPokemon(newId(), speciesId, captureLevel, bigHp = dex.bigHp(speciesId))
        p.known += dex.levelUpMovesUpTo(speciesId, p.level)
        p.autoAssign()
        caught += p
        val toTeam = teamIds.size < teamSize
        if (toTeam) teamIds += p.uid
        return CaptureResult(p, toTeam)
    }

    fun addToTeam(uid: String): Boolean {
        if (find(uid) == null || uid in teamIds || teamIds.size >= teamSize) return false
        teamIds += uid; return true
    }

    fun removeFromTeam(uid: String): Boolean = teamIds.remove(uid)

    fun moveInTeam(from: Int, to: Int): Boolean {
        if (from !in teamIds.indices || to !in teamIds.indices) return false
        teamIds.add(to, teamIds.removeAt(from)); return true
    }

    /** Permanently removes a Pokemon from the base and the team. */
    fun release(uid: String): Boolean {
        teamIds.remove(uid)
        return caught.removeAll { it.uid == uid }
    }

    // ---------------------------------------------------------------- save / load

    fun toJson(): String = Json.write(linkedMapOf(
        "v" to 1, "captureLevel" to captureLevel, "team" to teamIds.toList(), "pokemon" to caught.map { it.toJson() },
    ))

    companion object {
        fun fromJson(text: String, teamSize: Int = 6, newId: () -> String = { UUID.randomUUID().toString() }): Roster {
            val o = Json.parse(text).obj()
            val r = Roster(teamSize, newId)
            r.setCaptureLevel(o["captureLevel"].intOrNull() ?: 1)
            o["pokemon"].list().forEach { r.caught += CaughtPokemon.fromJson(it.obj()) }
            o["team"].list().map { it.str() }.filter { id -> r.caught.any { it.uid == id } }.take(teamSize).forEach { r.teamIds += it }
            return r
        }
    }
}

// ---------------------------------------------------------------- bridge into the battle engine

/** The "nil" move: slot 1, or an empty slot. Attack value 0, no effects. */
val NIL_MOVE = MoveSpec("(nil)", PType.NORMAL, Category.STATUS, 100)

fun CaughtPokemon.toCombatant(dex: Pokedex): Combatant {
    val sp = requireNotNull(dex.species(looks) ?: dex.species(speciesId)) { "Unknown species $speciesId" }
    return Combatant(fullName(dex), sp.types, level, sp.isLegendary, maxHp, hp)
}

/** The engine Choice for a slot (1..6). Slot 1 and empty slots give an attack of 0. */
fun CaughtPokemon.choiceFor(slot: Int, dex: Pokedex): Choice {
    val move = dex.move(slotMoveId(slot))?.toSpec() ?: NIL_MOVE
    return Choice(slot, move)
}

/** After a battle, copy the surviving HP back to the caught Pokemon. */
fun CaughtPokemon.applyBattleState(c: Combatant) = setHp(c.hp)
