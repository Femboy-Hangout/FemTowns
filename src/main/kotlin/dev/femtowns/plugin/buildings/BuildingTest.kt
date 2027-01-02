package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.camps.Camp
import org.bukkit.command.CommandSender
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

/**
 * `/femtowns buildtest` builds everything a town can have around a camp, and checks every block of it. For the live test,
 * and to look at the buildings in every kind of land. It isn't undone afterwards. In a town it only checks what's there.
 */
class BuildingTest(private val plugin: FemTownsPlugin) {
    /** For the live tests: Folia's console doesn't print what `/execute if block` found. */
    fun tellBlock(sender: CommandSender, x: Int, y: Int, z: Int) {
        val world = plugin.server.worlds.first()
        plugin.server.regionScheduler.run(plugin, world, x shr 4, z shr 4) { _ -> say(sender, "block $x $y $z is ${world.getBlockAt(x, y, z).type.key}") }
    }

    private val busy: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    fun run(sender: CommandSender, camp: Camp, land: Land, colour: String) {
        val world = plugin.server.getWorld(camp.world) ?: return say(sender, "the world of camp ${camp.id} isn't loaded")
        val y = camp.y ?: return say(sender, "nobody has been at camp ${camp.id} yet, go there first")
        val builds = plugin.builds ?: return say(sender, "the database doesn't work")
        val town = plugin.towns?.atCamp(camp.id)
        if (town != null && (town.stage < 2 || town.growing != null)) return say(sender, "${town.name} has no finished buildings")
        if (!busy.add(camp.id)) return say(sender, "camp ${camp.id} is still being built")
        val stage = town?.stage ?: STAGE
        say(sender, "${if (town == null) "building at" else "checking"} camp ${camp.id}")
        val construction = plugin.construction
        val built: CompletableFuture<Pair<Build, Int>> = if (town != null) CompletableFuture.completedFuture(builds.of(camp.id) to 0)
        else construction.prepare(world, camp, y, stage, builds.of(camp.id))
            .thenCompose { ready -> builds.change(camp.id) { it.copy(levels = ready.levels) } }
            .thenApply { it.copy(land = land, colour = colour) }
            .thenCompose { build -> construction.build(world, camp, y, build, stage).thenApply { build to it } }
        built.thenCompose { (build, changed) ->
            construction.problems(world, camp, y, build, stage).thenApply { wrong ->
                wrong.take(MOST_LINES).forEach { say(sender, "buildtest ${camp.id}: $it") }
                val steps = build.levels.entries.joinToString { (plot, level) -> "$plot ${level - (y - 1)}" }
                say(sender, "buildtest ${camp.id} done: changed=$changed problems=${wrong.size} land=${build.land} heights: $steps")
            }
        }.whenComplete { _, error ->
            busy -= camp.id
            if (error == null) return@whenComplete
            say(sender, "buildtest ${camp.id} failed, see the console")
            plugin.logger.log(Level.WARNING, "The building test at camp ${camp.id} failed", error)
        }
    }

    private fun say(to: CommandSender, text: String) = to.sendPlainMessage("[FemTowns] $text")

    private companion object {
        const val STAGE = 4
        const val MOST_LINES = 30
    }
}
