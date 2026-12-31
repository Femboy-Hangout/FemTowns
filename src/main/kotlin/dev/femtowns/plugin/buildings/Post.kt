package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.residents.Mount

/**
 * Someone who has a place in a building instead of next to the fire. [role] is saved in the villager or horse, so it has to stay. [x]
 * and [z] are the block they stand on in the building's file, and they look out of its front. A [stall] is for a horse, and those
 * stand in the middle of 2 x 2 blocks.
 */
enum class Post(val role: String, val plot: Plot, private val x: Int, private val z: Int, val stall: Int? = null) {
    SMITH("smith", Plot.SMITHY, 6, 9),
    STABLEHAND("stablehand", Plot.STABLE, 6, 8),
    EXPLORER("explorer", Plot.MARKET, 6, 10),
    GUARD("guard", Plot.GUARD_HOUSE, 9, 3),
    STALL_1("stall1", Plot.STABLE, 2, 10, stall = 1),
    STALL_2("stall2", Plot.STABLE, 5, 10, stall = 2),
    STALL_3("stall3", Plot.STABLE, 8, 10, stall = 3);

    /** How big the building is in its file, where the front looks north. */
    private val sideways get() = Turn.of(plot.area).let { it == Turn.CLOCKWISE || it == Turn.COUNTERCLOCKWISE }
    private val width get() = if (sideways) plot.area.depth else plot.area.width
    private val depth get() = if (sideways) plot.area.width else plot.area.depth

    /** From the north-west corner of the campfire: exactly where they stand. */
    fun spot(): Pair<Double, Double> {
        val turn = Turn.of(plot.area)
        val more = if (stall == null) 0 else 1
        val (x1, z1) = turn.place(x, z, width, depth)
        val (x2, z2) = turn.place(x + more, z + more, width, depth)
        return plot.area.x.first + (x1 + x2 + 1) / 2.0 to plot.area.z.first + (z1 + z2 + 1) / 2.0
    }

    /** One step ahead of them. */
    fun front(): Pair<Int, Int> {
        val turn = Turn.of(plot.area)
        val (x1, z1) = turn.place(x, z, width, depth)
        val (x2, z2) = turn.place(x, z - 1, width, depth)
        return x2 - x1 to z2 - z1
    }

    /** [level] is the height of the building's floor. [isOpen] is false when nobody should be there. [mount] is the horse in a stall. */
    data class Place(val post: Post, val level: Int, val isOpen: Boolean, val mount: Mount? = null)

    companion object {
        fun of(role: String): Post? = entries.firstOrNull { it.role == role }
    }
}
