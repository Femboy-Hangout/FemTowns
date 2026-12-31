package dev.femtowns.plugin.buildings

/**
 * What an upgrade costs in materials, and what's been brought so far. A material can be a group, like every kind of log.
 * Taking the items and saving happen elsewhere. This only says how many.
 */
data class HandIn(val needs: Map<String, Int>, val given: Map<String, Int> = emptyMap()) {
    init {
        require(needs.values.all { it > 0 })
    }

    fun missing(material: String): Int = ((needs[material] ?: 0) - (given[material] ?: 0)).coerceAtLeast(0)

    /** How many to take from someone who has [has]. Never more than what's still missing. */
    fun takes(material: String, has: Int): Int = minOf(has.coerceAtLeast(0), missing(material))

    fun with(material: String, amount: Int): HandIn {
        require(amount in 0..missing(material)) { "$amount $material is more than what's missing" }
        return copy(given = given + (material to (given[material] ?: 0) + amount))
    }

    val isComplete get() = needs.keys.all { missing(it) == 0 }

    /** 0 to 100. Every material counts the same, or 512 bricks would drown 32 diamonds. Only 100 when it's really done. */
    val percent: Int
        get() {
            if (isComplete) return 100
            return (needs.entries.sumOf { (material, need) -> (need - missing(material)).toDouble() / need } / needs.size * 100).toInt().coerceAtMost(99)
        }
}
