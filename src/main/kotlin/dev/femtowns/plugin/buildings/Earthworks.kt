package dev.femtowns.plugin.buildings

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The land of a town is one flat square at the height of the campfire, so everything in it is level and no path needs steps. Outside
 * that a soft slope goes up or down to the land the world made, a little uneven so it doesn't look like a pyramid.
 */
object Earthworks {
    /**
     * How far the slope goes outside the square. What's still higher or lower there stays a cliff. This can be outside the town's own
     * chunks, but always in the ones around it that nobody can claim, see [dev.femtowns.plugin.lands.CampClaims].
     */
    const val SLOPE = 14
    /** How deep holes and lakes are filled. Below that the town just hangs over it. */
    const val DEEPEST = 40
    /** How far the ground of the camp itself goes, up to the path along the buildings. Something stands there, so only bare ground changes. */
    const val CAMP = 13

    /** How far outside the square this is. 0 or less is in it. */
    fun outside(dx: Int, dz: Int) = maxOf(abs(dx), abs(dz)) - Plot.REACH

    fun isCamp(dx: Int, dz: Int) = maxOf(abs(dx), abs(dz)) <= CAMP

    /** How much higher or lower than the town the land may be here, or null where it's left alone. Never a jump of more than one block. */
    fun room(dx: Int, dz: Int): Int? {
        // Round at the corners.
        val far = hypot(maxOf(abs(dx) - Plot.REACH, 0).toDouble(), maxOf(abs(dz) - Plot.REACH, 0).toDouble())
        if (far > SLOPE) return null
        val rise = if (far < 4) far / 2 else 2 + (far - 4) * 0.75
        val bumps = sin(dx / 4.0) * sin(dz / 4.0) * minOf(far / 4, 1.0)
        return floor(rise + bumps).toInt().coerceAtLeast(0)
    }

    /** How high the ground gets where it's [now] high. [level] is the town's. */
    fun target(now: Int, dx: Int, dz: Int, level: Int): Int = room(dx, dz)?.let { now.coerceIn(level - it, level + it) } ?: now

    /** Some grass to walk through, so new ground isn't bare. Always in the same spots. */
    fun hasPlant(x: Int, z: Int) = Math.floorMod(x * 7919 xor z * 104729 xor (x * z * 31), 5) == 0

    /** What someone did to a yard: [placed] blocks that don't come from nature, and how many they [dug] away. */
    data class Work(val placed: Int, val dug: Int) {
        /** A few holes are from a creeper or an enderman. */
        val isNothing get() = placed == 0 && dug <= 8
    }
}
