package dev.femtowns.plugin.buildings

import kotlin.math.abs

/**
 * Makes room for a building on uneven ground: it digs into a hill, and stands on a stone foundation where the ground is
 * lower. There's always a way, so nobody pays for an upgrade that can't be built.
 */
object Ground {
    /** A building never stands more than this above or below the campfire, so you can still walk there. */
    const val MAX_FROM_CAMP = 4
    /** How deep a foundation goes. Over a cliff or deep water it just ends. */
    const val MAX_FOUNDATION = 12

    /** What one column needs. [foundation] are the heights to fill with stone, [dig] the heights to clear. */
    data class Column(val foundation: IntRange, val dig: IntRange)

    /**
     * The height of layer 0 of a building, the one that takes the place of the ground. [tops] is the highest solid block
     * of every column of the plot, or the surface where there's water, so a building never ends up under it.
     */
    fun level(tops: List<Int>, camp: Int): Int {
        require(tops.isNotEmpty())
        // The height that moves the least earth.
        return tops.sorted()[tops.size / 2].coerceIn(camp - MAX_FROM_CAMP, camp + MAX_FROM_CAMP)
    }

    /** [solid] is the highest solid block, so the bottom of a lake and not its surface. [height] is the building's. */
    fun column(solid: Int, level: Int, height: Int): Column = Column(
        foundation = maxOf(solid + 1, level - MAX_FOUNDATION)..<level,
        // Everything from the floor up goes, trees and hill tops included.
        dig = level..maxOf(level + height - 1, solid),
    )

    /** How many steps there are between the building and the camp, for the path. */
    fun steps(level: Int, camp: Int) = abs(level - camp)
}
