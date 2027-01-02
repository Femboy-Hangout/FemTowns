package dev.femtowns.plugin.buildings

/** Where the lantern posts and the sign of a yard can go, in blocks from the campfire. They're always inside the yard. */
object YardMarks {
    /** How far a post may move along the edge when something stands in the corner. Less than half a yard, so two never meet. */
    private const val MOST_ASIDE = 7

    /** For each corner the spots to try, the corner itself first. The corner closest to the fire comes first and gets the sign. */
    fun posts(yard: Plot): List<List<Pair<Int, Int>>> {
        val area = yard.area
        val corners = listOf(area.x.first, area.x.last).flatMap { x -> listOf(area.z.first, area.z.last).map { z -> x to z } }
        return corners.sortedBy { (x, z) -> x * x + z * z }.map { (x, z) ->
            val inX = if (x == area.x.first) 1 else -1
            val inZ = if (z == area.z.first) 1 else -1
            listOf(x to z) + (1..MOST_ASIDE).flatMap { listOf(x + it * inX to z, x to z + it * inZ) }
        }
    }

    /** The spots to try for the sign, next to the post at [x], [z]. */
    fun signs(yard: Plot, x: Int, z: Int): List<Pair<Int, Int>> =
        listOf(1 to 0, 0 to 1, -1 to 0, 0 to -1, 1 to 1, -1 to -1, 1 to -1, -1 to 1).map { (dx, dz) -> x + dx to z + dz }.filter { (sx, sz) -> yard.area.contains(sx, sz) }
}
