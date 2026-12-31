package dev.femtowns.plugin.residents

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.generator.structure.Structure
import org.bukkit.plugin.Plugin
import java.util.concurrent.CompletableFuture
import kotlin.math.hypot

/**
 * Finds a structure in land nobody has been to, a little every tick. The game's own search looks at everything at once, which
 * freezes the server when there's nothing near. It divides the world in squares with one structure at most, and with a radius
 * of 0 it only looks in the one you ask about.
 */
class StructureSearch(private val plugin: Plugin) {
    /** [place] is null when there's nothing. The rest is for the console: how many times it looked, and the most milliseconds in one tick. */
    class Result(val place: Pair<Int, Int>?, val looked: Int, val longest: Long)

    /**
     * From near to far, at most [most] blocks away. [spacing] is how many chunks wide those squares are, from the structure's set.
     * [skip] is for places that don't count.
     */
    fun find(world: World, x: Int, z: Int, structures: List<Structure>, spacing: Int, most: Int, skip: (Int, Int) -> Boolean): CompletableFuture<Result> {
        val answer = CompletableFuture<Result>()
        var looked = 0
        var longest = 0L
        fun done(place: Pair<Int, Int>?) = answer.complete(Result(place, looked, longest / 1_000_000))
        val left = ArrayDeque(squares(x shr 4, z shr 4, spacing, most).flatMap { square -> structures.map { square to it } })
        var isChecking = false
        fun look(): Boolean {
            val (square, structure) = left.removeFirstOrNull() ?: return true.also { done(null) }
            looked++
            val at = Location(world, square.first * 16.0 + 8, 64.0, square.second * 16.0 + 8)
            val found = world.locateNearestStructure(at, structure, 0, false)?.location ?: return false
            if (hypot(found.x - x, found.z - z) > most || !world.worldBorder.isInside(found) || skip(found.blockX, found.blockZ)) return false
            isChecking = true
            // Folia would wait for that far away land here, so it's asked from a thread that may wait.
            plugin.server.asyncScheduler.runNow(plugin) { _ ->
                try {
                    if (world.isChunkGenerated(found.blockX shr 4, found.blockZ shr 4)) isNext(world, x, z) { isChecking = false }
                    else done(found.blockX to found.blockZ)
                } catch (e: Throwable) {
                    answer.completeExceptionally(e)
                }
            }
            return true
        }
        plugin.server.regionScheduler.runAtFixedRate(plugin, world, x shr 4, z shr 4, { task: ScheduledTask ->
            val start = System.nanoTime()
            try {
                while (!isChecking && !answer.isDone && System.nanoTime() - start < MOST_PER_TICK) if (look()) break
                longest = maxOf(longest, System.nanoTime() - start)
            } catch (e: Throwable) {
                answer.completeExceptionally(e)
            }
            if (answer.isDone) task.cancel()
        }, 1, 1)
        return answer
    }

    private fun isNext(world: World, x: Int, z: Int, job: () -> Unit) = plugin.server.regionScheduler.execute(plugin, world, x shr 4, z shr 4, job)

    companion object {
        /** A tick is 50 milliseconds, and this is 2. */
        private const val MOST_PER_TICK = 2_000_000L

        /** One chunk in every square that can have something within [most] blocks of this chunk, the nearest first. */
        fun squares(chunkX: Int, chunkZ: Int, spacing: Int, most: Int): List<Pair<Int, Int>> {
            val rings = most / 16 / spacing + 1
            val middleX = Math.floorDiv(chunkX, spacing)
            val middleZ = Math.floorDiv(chunkZ, spacing)
            fun middle(square: Int) = square * spacing + spacing / 2
            // From this chunk to the nearest side of a square.
            fun away(chunk: Int, square: Int) = maxOf(square * spacing - chunk, chunk - (square * spacing + spacing - 1), 0).toDouble()
            return (-rings..rings).flatMap { dx -> (-rings..rings).map { dz -> middleX + dx to middleZ + dz } }
                .filter { (x, z) -> hypot(away(chunkX, x), away(chunkZ, z)) * 16 <= most + 16 }
                .map { (x, z) -> middle(x) to middle(z) }
                .sortedBy { (x, z) -> hypot((x - chunkX).toDouble(), (z - chunkZ).toDouble()) }
        }
    }
}
