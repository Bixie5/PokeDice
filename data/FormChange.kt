package pokedice.data

/**
 * Form changes that are not evolutions. Each is reversible with the item in the bag.
 * [fuse] = species names the player must also own (Kyurem needs Zekrom/Reshiram...).
 * Mega Evolution is driven by the shop's Mega Stone list; Primal Reversion by the orbs below.
 */
data class FormRule(val form: String, val item: String, val fuse: String? = null, val temporary: Boolean = false)

object FormChanges {
    val RULES = listOf(
        FormRule("shaymin-sky", "gracidea"),
        FormRule("hoopa-unbound", "prison-bottle"),
        FormRule("tornadus-therian", "reveal-glass"), FormRule("thundurus-therian", "reveal-glass"),
        FormRule("landorus-therian", "reveal-glass"), FormRule("enamorus-therian", "reveal-glass"),
        FormRule("dialga-origin", "adamant-crystal"), FormRule("palkia-origin", "lustrous-globe"), FormRule("giratina-origin", "griseous-core"),
        FormRule("zacian-crowned", "rusted-sword"), FormRule("zamazenta-crowned", "rusted-shield"),
        FormRule("kyurem-black", "dna-splicers", "zekrom"), FormRule("kyurem-white", "dna-splicers", "reshiram"),
        FormRule("necrozma-dusk", "n-solarizer", "solgaleo"), FormRule("necrozma-dawn", "n-lunarizer", "lunala"),
        FormRule("calyrex-ice", "reins-of-unity", "glastrier"), FormRule("calyrex-shadow", "reins-of-unity", "spectrier"),
        FormRule("kyogre-primal", "blue-orb", temporary = true), FormRule("groudon-primal", "red-orb", temporary = true),
    )
    const val MEGA_RING = "mega-ring"
    const val RAYQUAZA = "rayquaza-mega"
}
