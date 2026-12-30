package dev.femtowns.plugin.residents

/** What the smith asks for repairing something that's completely worn out. Less worn costs less. */
data class RepairPrices(
    val simple: Int = 25,
    val diamond: Int = 100,
    val netherite: Int = 250,
    val rare: Int = 400,
) {
    /**
     * [material] is the item's type, like `IRON_SWORD`. [custom] is gear from FemItems, and [rare] the kind that has its
     * own repair item, like boss gear and platinum. A lot of boss armour is made of leather, so that goes first.
     */
    fun full(material: String, custom: Boolean, rare: Boolean): Int = when {
        custom && rare -> this.rare
        material.startsWith("NETHERITE_") -> netherite
        !custom && (material in SIMPLE || material.substringBefore('_') in SIMPLE_MATERIALS) -> simple
        // Diamond, elytras, tridents, maces, other custom gear, and whatever the game adds later.
        else -> diamond
    }

    companion object {
        private val SIMPLE_MATERIALS = setOf("WOODEN", "STONE", "COPPER", "GOLDEN", "IRON", "CHAINMAIL", "LEATHER")
        private val SIMPLE = setOf(
            "BOW", "CROSSBOW", "SHIELD", "FISHING_ROD", "SHEARS", "FLINT_AND_STEEL", "BRUSH", "TURTLE_HELMET",
            "CARROT_ON_A_STICK", "WARPED_FUNGUS_ON_A_STICK",
        )

        /** Only pays for the part that's worn, rounded up, and never less than 1. [discount] is in percent. */
        fun price(full: Int, damage: Int, maxDamage: Int, discount: Int): Int {
            val top = full.toLong() * damage.coerceIn(0, maxDamage) * (100 - discount)
            val bottom = maxDamage * 100L
            return ((top + bottom - 1) / bottom).toInt().coerceAtLeast(1)
        }
    }
}
