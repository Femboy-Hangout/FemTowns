package dev.femtowns.plugin.buildings

/**
 * Makes room for a building on uneven ground: it digs into a hill, and stands on a stone foundation where the ground is
 * lower. There's always a way, so nobody pays for an upgrade that can't be built.
 */
object Ground {
    /** How deep a foundation goes. Over a cliff or deep water it just ends. */
    const val MAX_FOUNDATION = 12

    /** What one column needs. [foundation] are the heights to fill with stone, [dig] the heights to clear. */
    data class Column(val foundation: IntRange, val dig: IntRange)

    /** [solid] is the highest solid block, so the bottom of a lake and not its surface. [height] is the building's. */
    fun column(solid: Int, level: Int, height: Int): Column = Column(
        foundation = maxOf(solid + 1, level - MAX_FOUNDATION)..<level,
        // Everything from the floor up goes, trees and hill tops included.
        dig = level..maxOf(level + height - 1, solid),
    )
}
