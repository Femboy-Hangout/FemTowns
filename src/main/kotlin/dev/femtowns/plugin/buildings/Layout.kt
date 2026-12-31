package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.camps.Camp

/** A rectangle of ground, in blocks from the campfire. Both ends count. */
data class Area(val x: IntRange, val z: IntRange) {
    val width get() = x.last - x.first + 1
    val depth get() = z.last - z.first + 1

    fun contains(dx: Int, dz: Int) = dx in x && dz in z

    /** Whether there are fewer than [gap] free blocks between the two. */
    fun isCloserThan(gap: Int, other: Area) =
        x.first - gap <= other.x.last && other.x.first - gap <= x.last && z.first - gap <= other.z.last && other.z.first - gap <= z.last
}

/**
 * Where everything in a town goes, seen from the campfire. A plot belongs to one building or one yard for good, so an
 * upgrade can never touch a yard or a building that's there already.
 *
 * The land is 5 x 5 chunks around the fire's chunk. The fire can be anywhere in that chunk, so only [REACH] blocks to
 * every side are always inside it. The camp keeps the middle, small plots go along its four sides and big ones in the corners:
 * ```
 *   corner | side side | corner
 *   side   |   camp    | side
 *   side   |           | side
 *   corner | side side | corner
 *              gate
 * ```
 */
enum class Plot(val area: Area, val stage: Int, val isYard: Boolean = false) {
    FIRST_YARD(Area(17..32, 17..32), stage = 2, isYard = true),
    HOUSE(Area(-13..-2, 16..30), stage = 2),
    SECOND_HOUSE(Area(2..13, 16..30), stage = 2),
    WELL(Area(16..30, -13..-2), stage = 2),
    FARM(Area(16..30, 2..13), stage = 2),

    SECOND_YARD(Area(-32..-17, -32..-17), stage = 3, isYard = true),
    SMITHY(Area(-13..-2, -30..-16), stage = 3),
    STABLE(Area(2..13, -30..-16), stage = 3),
    MARKET(Area(-30..-16, -13..-2), stage = 3),
    THIRD_HOUSE(Area(-30..-16, 2..13), stage = 3),

    TOWN_HALL(Area(17..32, -32..-17), stage = 4),
    GUARD_HOUSE(Area(-32..-17, 17..32), stage = 4),
    /** Where the road south leaves the town. The houses reach up to it, so it's only two deep. */
    GATE(Area(-5..5, 31..32), stage = 4);

    /** One of the eight that look out on the camp. */
    val isNextToCamp get() = !isYard && area.width != area.depth && this != GATE

    companion object {
        const val REACH = 32
        /** The camp's own ground. Its tents stay. */
        val CAMP = Area(-Camp.PROTECTED..Camp.PROTECTED, -Camp.PROTECTED..Camp.PROTECTED)

        /** What [dx], [dz] blocks from the fire belongs to, or null for a path or the edge. */
        fun at(dx: Int, dz: Int): Plot? = entries.firstOrNull { it.area.contains(dx, dz) }

        /** The only ground where a founder and helpers can build in a town of this [stage]. */
        fun canBuild(stage: Int, dx: Int, dz: Int): Boolean = at(dx, dz).let { it != null && it.isYard && it.stage <= stage }

        /**
         * For water, pistons and other things that move from one block to the next: may it go from here to there? Only within
         * the same yard, so nothing gets pushed or poured out of it, or into it from outside.
         */
        fun canMove(stage: Int, fromX: Int, fromZ: Int, toX: Int, toZ: Int): Boolean =
            canBuild(stage, fromX, fromZ) && at(fromX, fromZ) == at(toX, toZ)

        /** What an upgrade to [stage] adds. */
        fun newIn(stage: Int): List<Plot> = entries.filter { it.stage == stage }
    }
}
