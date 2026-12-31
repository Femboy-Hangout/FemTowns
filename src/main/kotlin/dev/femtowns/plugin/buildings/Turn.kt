package dev.femtowns.plugin.buildings

import kotlin.math.abs

/**
 * How a building is turned so its front looks at the camp. In its file the front faces north, so that's how it stands
 * south of the camp.
 */
enum class Turn {
    NONE, CLOCKWISE, HALF, COUNTERCLOCKWISE;

    /** Where the block at [x], [z] of a building of [width] by [depth] ends up, counted from the plot's north-west corner. */
    fun place(x: Int, z: Int, width: Int, depth: Int): Pair<Int, Int> = when (this) {
        NONE -> x to z
        CLOCKWISE -> depth - 1 - z to x
        HALF -> width - 1 - x to depth - 1 - z
        COUNTERCLOCKWISE -> z to width - 1 - x
    }

    companion object {
        /** By the side of the camp the plot is on. In the corners the front looks north or south. */
        fun of(area: Area): Turn {
            // Twice the middle, to stay with whole numbers.
            val x = area.x.first + area.x.last
            val z = area.z.first + area.z.last
            return when {
                abs(x) > abs(z) -> if (x > 0) COUNTERCLOCKWISE else CLOCKWISE
                else -> if (z > 0) NONE else HALF
            }
        }
    }
}
