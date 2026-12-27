package dev.femtowns.plugin.lands

data class ChunkPos(val x: Int, val z: Int)

/** The square of chunks around a town's centre chunk. */
object TownArea {
    const val RADIUS = 2
    /** Free chunks wanted around a town, so it never touches someone's land. */
    const val MARGIN = 2

    fun chunks(centre: ChunkPos, radius: Int = RADIUS): List<ChunkPos> =
        (-radius..radius).flatMap { dx -> (-radius..radius).map { dz -> ChunkPos(centre.x + dx, centre.z + dz) } }
}
