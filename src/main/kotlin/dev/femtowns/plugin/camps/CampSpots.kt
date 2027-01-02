package dev.femtowns.plugin.camps

import org.bukkit.World
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.AsyncStructureSpawnEvent
import org.bukkit.generator.structure.Structure
import org.bukkit.plugin.Plugin
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import kotlin.math.abs
import kotlin.math.floor

/**
 * Keeps camps off steep mountains. A town is flat, so there it would end at a cliff of twenty blocks or more.
 *
 * The land isn't there yet when the game picks a spot, so this asks the same thing the game asks to put a camp on the ground. Bukkit
 * doesn't have that, so it goes through the server itself. If that ever changes, camps can be on mountains again and nothing else breaks.
 */
class CampSpots(private val plugin: Plugin, private val structure: Structure?) : Listener {
    private class Heights(val world: Any, val generator: Any, val state: Any, val surface: Any, val method: Method) {
        /** Any thread can ask: it only calculates. */
        fun at(x: Int, z: Int) = method.invoke(generator, x, z, surface, world, state) as Int
    }

    private val isBroken = AtomicBoolean()

    /** Runs on the threads that make land. */
    @EventHandler(ignoreCancelled = true)
    fun choosing(event: AsyncStructureSpawnEvent) {
        if (structure == null || event.structure != structure || isBroken.get()) return
        try {
            val box = event.boundingBox
            val x = floor((box.minX + box.maxX) / 2).toInt()
            val z = floor((box.minZ + box.maxZ) / 2).toInt()
            val heights = heights(event.world)
            val fire = heights.at(x, z)
            val steep = steep(AROUND.flatMap { dx -> AROUND.map { dz -> heights.at(x + dx, z + dz) - fire } })
            if (steep <= MOST_STEEP) return
            event.isCancelled = true
            plugin.logger.info("No camp at $x, $z: $steep% of the land is too steep for a town")
        } catch (e: Exception) {
            if (!isBroken.getAndSet(true)) plugin.logger.log(Level.WARNING, "Can't see how steep land is on this server version, so camps can be on mountains.", e)
        }
    }

    private fun heights(world: World): Heights {
        val level = world.javaClass.getMethod("getHandle").invoke(world)
        val chunks = level.javaClass.getMethod("getChunkSource").invoke(level)
        val generator = chunks.javaClass.getMethod("getGenerator").invoke(chunks)
        val method = generator.javaClass.methods.first { it.name == "getFirstFreeHeight" && it.parameterCount == 5 }
        val surface = method.parameterTypes[2].enumConstants.first { (it as Enum<*>).name == "WORLD_SURFACE_WG" }
        return Heights(level, generator, chunks.javaClass.getMethod("randomState").invoke(chunks), surface, method)
    }

    companion object {
        /** The town and most of the slope around it, in nine by nine points. */
        val AROUND = -44..44 step 11
        /** More than the slope around a town can hide, see [dev.femtowns.plugin.buildings.Earthworks]. */
        const val TOO_FAR = 12
        /** Good places have up to 15%, a bad one has half of its land or more. */
        const val MOST_STEEP = 25

        /** How much of the land is too far above or below the campfire, in percent. */
        fun steep(heights: List<Int>): Int = heights.count { abs(it) > TOO_FAR } * 100 / heights.size
    }
}
