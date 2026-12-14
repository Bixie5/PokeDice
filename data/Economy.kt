package pokedice.data

/** A shop item. [kind]: ball, heal, stone, evo, mega, z, tm, key, berry, battle, vitamin, held, tera, other. */
data class Item(val id: String, val name: String, val category: String, val price: Long, val sellable: Boolean, val kind: String) {
    /** Things you only ever need one of (TMs, Mega Stones, key items). */
    val unique: Boolean get() = kind in setOf("tm", "mega", "key", "z", "tera") && !id.endsWith("tera-shard")
    val sellPrice: Long get() = price / 2
}

/** Mega Stone [itemId] turns species [speciesId] into form [formId]. */
data class MegaEntry(val itemId: String, val speciesId: Int, val formId: Int)

/**
 * One way a Pokemon evolves: into [to] (a species or form id) from [from] (null = any ordinary form of the earlier
 * species), at [level] and/or using [item], and/or something the player confirms by hand ([cond]).
 */
data class EvoEdge(val to: Int, val from: Int?, val level: Int?, val item: String?, val trade: Boolean, val cond: String?)

class Shop(val items: List<Item>, val mega: List<MegaEntry>, val tmMoves: Map<Int, String>, val edges: List<EvoEdge>) {
    val byId: Map<String, Item> = items.associateBy { it.id }
    fun item(id: String): Item? = byId[id]
    fun name(id: String): String = byId[id]?.name ?: id
    /** TM item of a move, if the shop sells one. */
    fun tmFor(moveId: Int): Item? = tmMoves[moveId]?.let { byId[it] }

    companion object {
        val EMPTY = Shop(emptyList(), emptyList(), emptyMap(), emptyList())

        fun parse(itemsJson: String, evoJson: String? = null): Shop {
            val r = Json.parse(itemsJson).obj()
            val items = r["items"].list().map { it.obj() }.map { Item(it["id"].str(), it["n"].str(), it["c"].str(), (it["p"] as Number).toLong(), it["s"].int() == 1, it["k"].str()) }
            val mega = r["mega"].list().map { it.obj() }.map { MegaEntry(it["item"].str(), it["sp"].int(), it["form"].int()) }
            val tms = r["tmMoves"].obj().mapKeys { it.key.toInt() }.mapValues { it.value.str() }
            val edges = evoJson?.let { j ->
                Json.parse(j).list().map { it.obj() }.map { EvoEdge(it["to"].int(), it["from"].intOrNull(), it["lv"].intOrNull(), it["item"] as String?, it["trade"] == true, it["cond"] as String?) }
            }.orEmpty()
            return Shop(items, mega, tms, edges)
        }
    }
}

/** The money rules from the economy document. All amounts are whole Poke Dollars. */
object Economy {
    const val MEGA_UNLOCK_STAGE3 = 3
    const val MEGA_UNLOCK_WINS = 100
    const val REPEAT_PERCENT = 20
    const val LOSS_PER_LEVEL = 20

    /** Team-size modifier in percent: 1 Pokemon 60% ... 6 Pokemon 115%. */
    fun teamPercent(size: Int): Int = when (size.coerceIn(1, 6)) { 1 -> 60; 2 -> 75; 3 -> 85; 4 -> 95; 5 -> 105; else -> 115 }

    val TRAINERS: List<Pair<String, Int>> = listOf(
        "Youngster / Lass / Bug Catcher" to 8, "School Kid" to 12, "Fisherman" to 16, "Hiker" to 20, "Breeder" to 24,
        "Black Belt" to 32, "Beauty" to 40, "Ace Trainer" to 48, "Veteran" to 64, "Gym Leader" to 100, "Elite Four" to 160, "Champion" to 200,
    )

    private fun pct(amount: Long, percent: Int): Long = (amount * percent + 50) / 100

    /** base x highest level x team modifier; repeat wins pay 20% of that. */
    fun reward(base: Int, highestLevel: Int, teamSize: Int, repeat: Boolean): Long {
        val full = pct(base.toLong() * highestLevel, teamPercent(teamSize))
        return if (repeat) pct(full, REPEAT_PERCENT) else full
    }

    /** 20 x highest level x team modifier. Whoever loses (NPC or friend) pays this. */
    fun penalty(highestLevel: Int, teamSize: Int): Long = pct(LOSS_PER_LEVEL.toLong() * highestLevel, teamPercent(teamSize))
}

/** Money, bag, victory count and NPC history. Saved next to the roster. */
class Wallet(
    var money: Long = 0,
    val bag: MutableMap<String, Int> = linkedMapOf(),
    var wins: Int = 0,
    val npcs: MutableMap<String, Int> = linkedMapOf(),
    /** When true (default) a TM move needs its TM in the bag as well as level 40. */
    var tmNeedsItem: Boolean = true,
) {
    fun count(id: String): Int = bag[id] ?: 0
    fun add(id: String, n: Int = 1) { if (n > 0) bag[id] = count(id) + n }
    fun remove(id: String, n: Int = 1): Boolean {
        if (n <= 0 || count(id) < n) return false
        val left = count(id) - n
        if (left == 0) bag.remove(id) else bag[id] = left
        return true
    }

    fun npcKey(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")

    fun toJson(): Map<String, Any?> = linkedMapOf("money" to money, "bag" to bag, "wins" to wins, "npcs" to npcs, "tmNeedsItem" to tmNeedsItem)

    companion object {
        fun fromJson(o: Map<String, Any?>?): Wallet {
            if (o == null) return Wallet()
            return Wallet(
                money = (o["money"] as Number? ?: 0L).toLong(),
                bag = o["bag"]?.obj().orEmpty().mapValues { it.value.int() }.toMutableMap().let { LinkedHashMap(it) },
                wins = o["wins"].intOrNull() ?: 0,
                npcs = o["npcs"]?.obj().orEmpty().mapValues { it.value.int() }.toMutableMap().let { LinkedHashMap(it) },
                tmNeedsItem = o["tmNeedsItem"] != false,
            )
        }
    }
}
