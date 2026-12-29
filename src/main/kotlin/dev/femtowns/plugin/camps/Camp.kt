package dev.femtowns.plugin.camps

import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One camp in the world. [x] and [z] are the campfire. [y] is only known once someone has been near, because camps are
 * noted as soon as their land is made. Never changes: [CampRegistry] swaps it for a new one.
 */
data class Camp(
    val id: Int,
    val world: UUID,
    val x: Int,
    val z: Int,
    val y: Int? = null,
    val foundBy: UUID? = null,
    /** Taken off the list by staff. Kept, so it's never noted again. */
    val removed: Boolean = false,
) {
    /** Protected ground: the camp and a few blocks around it. */
    fun covers(x: Int, z: Int) = abs(x - this.x) <= PROTECTED && abs(z - this.z) <= PROTECTED

    fun distance(x: Double, z: Double) = hypot(x - (this.x + 0.5), z - (this.z + 0.5))

    /** Whether this chunk is part of the land the camp needs to grow into a town. */
    fun needsChunk(chunkX: Int, chunkZ: Int, radius: Int) = max(abs(chunkX - (x shr 4)), abs(chunkZ - (z shr 4))) <= radius

    companion object {
        /** From the campfire to the edge of the tents. */
        const val HALF = 9
        const val PROTECTED = HALF + 3
    }
}

/** Rough directions, so a message helps without giving the spot away. */
enum class Direction {
    NORTH, NORTH_EAST, EAST, SOUTH_EAST, SOUTH, SOUTH_WEST, WEST, NORTH_WEST;

    val key = "direction." + name.lowercase().replace('_', '-')

    companion object {
        /** In Minecraft north is -z and east is +x. */
        fun of(dx: Double, dz: Double): Direction = entries[Math.floorMod((atan2(dx, -dz) / (Math.PI / 4)).roundToInt(), 8)]
    }
}

object Rough {
    /** How uneven some ground is, in blocks. A few trees or a single hole don't count. */
    fun steepness(heights: List<Int>): Int = heights.sorted().let { it[it.lastIndex * 9 / 10] - it[it.lastIndex / 10] }

    /** Blocks rounded to 500, or null when it's close by. */
    fun distance(blocks: Double): Int? = if (blocks < 250) null else ((blocks / 500).roundToInt() * 500).coerceAtLeast(500)
}
