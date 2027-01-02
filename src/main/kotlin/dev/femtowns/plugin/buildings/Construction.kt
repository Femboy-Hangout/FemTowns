package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.camps.Camp
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.concurrent.CompletableFuture

/** Everything a stage puts around a camp, one building after the other. */
class Construction(plugin: Plugin) {
    private val placer = BuildingPlacer(plugin)
    private val campKey = NamespacedKey(plugin, "camp")

    fun yards(stage: Int): List<Plot> = Plot.entries.filter { it.isYard && it.stage <= stage }

    /** Which buildings of [stage] have a design. */
    fun plots(stage: Int): List<Plot> = FILES.keys.filter { it.stage <= stage }

    /**
     * What has to be known before the first block changes: the kind of land and the height of every building. They all stand at the height
     * of the campfire. What's in [known] already stays: towns from before 0.13.0 have houses that are higher or lower. A yard with a
     * height but without a copy is still being made flat.
     */
    fun prepare(world: World, camp: Camp, y: Int, stage: Int, known: Build): CompletableFuture<Build> {
        val land = known.land?.let { CompletableFuture.completedFuture(it) } ?: placer.land(world, camp.x, y, camp.z)
        return land.thenApply { kind -> known.copy(land = kind, levels = (plots(stage) + yards(stage).filter { it.stage > known.stage }).associateWith { y - 1 } + known.levels) }
    }

    /**
     * Where the ground may still change. Once a yard is open it's the founder's, and a house makes its own plot flat. What comes in a
     * later stage is made flat already, so there's never a hill between the houses. [build] can be from before or after [prepare].
     */
    private fun isFree(y: Int, stage: Int, build: Build, open: Set<Plot>): (Int, Int) -> Boolean {
        // Only towns from before 0.13.0 have steps.
        val steps = Paths.cells(stage, y - 1) { build.levels[it] ?: (y - 1) }.filter { it.y != null && (it.y != y - 1 || it.stairs != null) }.mapTo(HashSet()) { it.x to it.z }
        return { dx, dz ->
            val plot = Plot.at(dx, dz)
            when {
                plot == null -> (dx to dz) !in steps
                plot.isYard -> plot !in open && (plot in build.levels || plot.stage > build.stage)
                else -> plot !in build.levels
            }
        }
    }

    /** Where something is still in a chest that would make way for [stage], or null. */
    fun fullChest(world: World, camp: Camp, y: Int, stage: Int, build: Build, builds: BuildRegistry): CompletableFuture<Location?> =
        placer.fullChest(world, camp.x, camp.z, y - 1, isFree(y, stage, build, builds.copies(camp.id)))

    /**
     * Makes the land flat and then opens the yards of [stage], with their posts. Before the houses, so it's never done over them. A yard
     * from before 0.13.0 that's on a hill is closed for a moment and made flat too, but only when nobody did anything in it.
     */
    fun openLand(world: World, camp: Camp, y: Int, stage: Int, build: Build, builds: BuildRegistry, sign: List<Component>): CompletableFuture<Int> =
        inTurn(yards(stage).filter { it in builds.copies(camp.id) }) { yard -> closeHill(world, camp, y, yard, builds) }.thenCompose {
            val free = isFree(y, stage, builds.of(camp.id), builds.copies(camp.id))
            val new = yards(stage).filter { it in builds.of(camp.id).levels && it !in builds.copies(camp.id) }
            placer.level(world, camp.x, camp.z, y - 1, free, { dx, dz -> Plot.at(dx, dz) in new }) { toFire(it, world, camp, y) }
        }.thenCompose { changed ->
            placer.clearHalfTrees(world, camp.x, camp.z, y - 1, owned(camp, build, builds))
                .thenCompose { copyYards(world, camp, stage, builds) }.thenCompose { markYards(world, camp, stage, builds, sign) }.thenApply { changed }
        }

    private fun closeHill(world: World, camp: Camp, y: Int, yard: Plot, builds: BuildRegistry): CompletableFuture<Unit> = builds.ground(camp.id, yard).thenCompose { bytes ->
        val copy = bytes?.let(YardCopy::read)
        if (copy == null || placer.isFlat(yard, copy, y - 1)) return@thenCompose CompletableFuture.completedFuture(Unit)
        var closed: CompletableFuture<Unit>? = null
        builds.change(camp.id) { it.copy(levels = it.levels + (yard to y - 1)) }
            .thenCompose { placer.work(world, camp.x, camp.z, yard, copy) { if (it.isNothing) closed = builds.closeYard(camp.id, yard) } }.thenCompose { closed ?: CompletableFuture.completedFuture(Unit) }
    }

    /** Where trees and ground are someone's or belong to a house. */
    private fun owned(camp: Camp, build: Build, builds: BuildRegistry): (Int, Int) -> Boolean {
        val open = builds.copies(camp.id)
        return { dx, dz -> Plot.at(dx, dz).let { it != null && (it in open || !it.isYard && it in build.levels) } }
    }

    /** How high the land is, to look at. */
    fun heights(world: World, camp: Camp, step: Int) = placer.heights(world, camp.x, camp.z, step)

    private fun sites(world: World, camp: Camp, build: Build, stage: Int) = plots(stage).map { plot ->
        BuildingPlacer.Site(world, camp.x, camp.z, plot, FILES.getValue(plot), build.land ?: Land.PLAINS, build.colour, build.levels.getValue(plot))
    }

    /** Safe to call again: it skips what's there. The answer is how many blocks changed. */
    fun build(world: World, camp: Camp, y: Int, build: Build, stage: Int, builds: BuildRegistry): CompletableFuture<Int> =
        inTurn(sites(world, camp, build, stage)) { site ->
            placer.build(site) { toFire(it, world, camp, y) }
        }
            .thenCompose { built -> placer.pave(world, camp.x, camp.z, y - 1, stage, build.land ?: Land.PLAINS, build.levels::getValue).thenApply { built.sum() + it } }
            .thenCompose { changed -> placer.clearHalfTrees(world, camp.x, camp.z, y - 1, owned(camp, build, builds)).thenApply { changed + it } }

    fun toFire(entity: Entity, world: World, camp: Camp, y: Int) {
        // Someone in a boat, or on a horse, can't be moved together with it.
        entity.leaveVehicle()
        // Someone who works in a building comes back by themselves when it's done, see CampFolk.
        if (entity.persistentDataContainer.has(campKey, PersistentDataType.INTEGER)) return entity.remove()
        entity.eject()
        entity.teleportAsync(Location(world, camp.x + 1.5, y.toDouble(), camp.z + 1.5))
    }

    /** From then on the founder can build in them, see [dev.femtowns.plugin.towns.YardGuard]. */
    private fun copyYards(world: World, camp: Camp, stage: Int, builds: BuildRegistry): CompletableFuture<Unit> =
        inTurn(yards(stage).filter { it !in builds.copies(camp.id) && it in builds.of(camp.id).levels }) { yard ->
            placer.copyYard(world, camp.x, camp.z, yard).thenCompose { copy -> builds.saveGround(camp.id, yard, copy::write) }
        }.thenApply { }

    /** Posts and a sign for every yard of [stage] that never got them. Only once: the founder may take them away. */
    fun markYards(world: World, camp: Camp, stage: Int, builds: BuildRegistry, sign: List<Component>): CompletableFuture<Unit> =
        inTurn(yards(stage).filter { it in builds.copies(camp.id) && it !in builds.marked(camp.id) }) { yard ->
            builds.ground(camp.id, yard).thenCompose { bytes -> placer.markYard(world, camp.x, camp.z, yard, YardCopy.read(bytes!!), sign) }
                .thenCompose { builds.saveMarked(camp.id, yard) }
        }.thenApply { }

    /** Every yard of [stage] that has a copy goes back to how it was. The answer is how many blocks changed. */
    fun clearYards(world: World, camp: Camp, y: Int, stage: Int, builds: BuildRegistry): CompletableFuture<Int> =
        inTurn(yards(stage)) { yard ->
            builds.ground(camp.id, yard).thenCompose { bytes ->
                if (bytes == null) CompletableFuture.completedFuture(0)
                else placer.clearYard(world, camp.x, camp.z, yard, YardCopy.read(bytes)) { toFire(it, world, camp, y) }
            }
        }.thenApply { it.sum() }

    /** What's wrong with what stands there. Only for tests. */
    fun problems(world: World, camp: Camp, y: Int, build: Build, stage: Int, builds: BuildRegistry, isTown: Boolean): CompletableFuture<List<String>> =
        inTurn(sites(world, camp, build, stage), placer::problems)
            .thenCompose { wrong -> placer.pathProblems(world, camp.x, camp.z, y - 1, stage, build.land ?: Land.PLAINS, build.levels::getValue).thenApply { wrong.flatten() + it } }
            .thenCompose { wrong -> placer.halfTrees(world, camp.x, camp.z, y - 1, owned(camp, build, builds)).thenApply { wrong + it } }
            // In a town the yards are the founder's, and an old one can be on a hill.
            .thenCompose { wrong -> if (isTown) CompletableFuture.completedFuture(wrong) else placer.landProblems(world, camp.x, camp.z, y - 1) { dx, dz -> Plot.at(dx, dz).let { it != null && !it.isYard && it in build.levels } }.thenApply { wrong + it } }

    private fun <A, B> inTurn(all: List<A>, job: (A) -> CompletableFuture<B>): CompletableFuture<List<B>> =
        all.fold(CompletableFuture.completedFuture(emptyList())) { before, one -> before.thenCompose { done -> job(one).thenApply { done + it } } }

    private companion object {
        val FILES = linkedMapOf(Plot.HOUSE to "house", Plot.SECOND_HOUSE to "small_house", Plot.WELL to "well", Plot.FARM to "farm",
            Plot.SMITHY to "smithy", Plot.STABLE to "stable", Plot.MARKET to "market", Plot.THIRD_HOUSE to "house",
            Plot.TOWN_HALL to "town_hall", Plot.GUARD_HOUSE to "guard_house", Plot.GATE to "gate")
    }
}
