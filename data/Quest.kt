package pokedice.data

/** One Gym Leader / Elite Four member / Champion. [team] is their canonical lineup (species ids); levels are scaled by [Quest]. */
data class QuestTrainer(
    val id: String, val name: String, val title: String, val type: String, val badge: String,
    val img: String, val bio: String, val team: List<Int>,
)
/** kind = gym | elite | champion. [base] is the trainer-class payout base from the economy table. */
data class QuestTier(val id: String, val name: String, val kind: String, val base: Int, val trainers: List<QuestTrainer>)
data class QuestRegion(val id: String, val name: String, val games: String, val order: Int, val tiers: List<QuestTier>) {
    /** Every trainer in the order they must be beaten: all gyms, then the Elite Four, then the Champion. */
    val ladder: List<Pair<QuestTier, QuestTrainer>> get() = tiers.flatMap { t -> t.trainers.map { t to it } }
}

class QuestData(val regions: List<QuestRegion>) {
    fun region(id: String): QuestRegion? = regions.firstOrNull { it.id == id }
    companion object {
        val EMPTY = QuestData(emptyList())
        fun parse(json: String?): QuestData {
            if (json.isNullOrBlank()) return EMPTY
            val rs = Json.parse(json).obj()["regions"].list().mapIndexed { i, r ->
                val o = r.obj()
                QuestRegion(o["id"].str(), o["name"].str(), o["games"].str(), i, o["tiers"].list().map { t ->
                    val to = t.obj()
                    QuestTier(to["id"].str(), to["name"].str(), to["kind"].str(), to["base"].int(), to["trainers"].list().map { x ->
                        val xo = x.obj()
                        QuestTrainer(xo["id"].str(), xo["name"].str(), xo["title"].str(), xo["type"].str(), xo["badge"].str(), xo["img"].str(),
                            xo["bio"].str(), xo["team"].list().map { it.int() })
                    })
                })
            }
            return QuestData(rs)
        }
    }
}

/** Difficulty scaling: later regions start higher, and inside a region every step up the ladder adds levels. */
object Quest {
    /** Level of the strongest Pokemon base for step [step] (0 = first Gym) of region number [order]. */
    fun trainerLevel(order: Int, step: Int, kind: String): Int {
        val bonus = when (kind) { "elite" -> 2; "champion" -> 4; else -> 0 }
        return (10 + 4 * order + 3 * step + bonus).coerceIn(5, 98)
    }

    /** Levels for a lineup: the last (ace) Pokemon is [base]+2, each one before it is a level lower. */
    fun levels(base: Int, size: Int): List<Int> = (0 until size).map { (base + 2 - (size - 1 - it)).coerceIn(5, 100) }
}

/** Which trainers the player has beaten (saved with the roster). */
class QuestLog(val done: MutableSet<String> = linkedSetOf()) {
    fun key(region: String, trainer: String) = "$region/$trainer"
    fun has(region: String, trainer: String) = key(region, trainer) in done
    fun toJson(): List<String> = done.toList()
    companion object {
        fun fromJson(v: Any?): QuestLog = QuestLog(((v as? List<*>) ?: emptyList<Any?>()).map { it.toString() }.toMutableSet())
    }
}
