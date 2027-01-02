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
     * What has to be known before the first block changes: the kind of land and the height of every building. What's in [known] already
     * stays, because the ground looks different once there are houses.
     */
    fun prepare(world: World, camp: Camp, y: Int, stage: Int, known: Build): CompletableFuture<Build> {
        val land = known.land?.let { CompletableFuture.completedFuture(it) } ?: placer.land(world, camp.x, y, camp.z)
        return land.thenCompose { kind ->
            inTurn(plots(stage).filter { it !in known.levels }) { plot -> placer.findLevel(world, camp.x, camp.z, plot, y).thenApply { plot to it } }
                .thenApply { known.copy(land = kind, levels = known.levels + it) }
        }
    }

    /** Where something is still in a chest that would make way for what comes after stage [from], up to [stage], or null. */
    fun fullChest(world: World, camp: Camp, y: Int, from: Int, stage: Int): CompletableFuture<Location?> =
        placer.fullChest(world, camp.x, camp.z, y - 1, plots(stage).filter { it.stage > from }, stage)

    private fun sites(world: World, camp: Camp, build: Build, stage: Int) = plots(stage).map { plot ->
        BuildingPlacer.Site(world, camp.x, camp.z, plot, FILES.getValue(plot), build.land ?: Land.PLAINS, build.colour, build.levels.getValue(plot))
    }

    /** Safe to call again: it skips what's there. The answer is how many blocks changed. */
    fun build(world: World, camp: Camp, y: Int, build: Build, stage: Int): CompletableFuture<Int> =
        inTurn(sites(world, camp, build, stage)) { site ->
            placer.build(site) { toFire(it, world, camp, y) }
        }
            .thenCompose { built -> placer.pave(world, camp.x, camp.z, y - 1, stage, build.land ?: Land.PLAINS, build.levels::getValue).thenApply { built.sum() + it } }
            .thenCompose { changed -> placer.clearHalfTrees(world, camp.x, camp.z, y - 1).thenApply { changed + it } }

    fun toFire(entity: Entity, world: World, camp: Camp, y: Int) {
        // Someone in a boat, or on a horse, can't be moved together with it.
        entity.leaveVehicle()
        // Someone who works in a building comes back by themselves when it's done, see CampFolk.
        if (entity.persistentDataContainer.has(campKey, PersistentDataType.INTEGER)) return entity.remove()
        entity.eject()
        entity.teleportAsync(Location(world, camp.x + 1.5, y.toDouble(), camp.z + 1.5))
    }

    /** Has to be saved before the founder gets to build in the yards of [stage]. */
    fun copyYards(world: World, camp: Camp, stage: Int, builds: BuildRegistry): CompletableFuture<Unit> =
        inTurn(yards(stage).filter { it !in builds.copies(camp.id) }) { yard ->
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
    fun problems(world: World, camp: Camp, y: Int, build: Build, stage: Int): CompletableFuture<List<String>> =
        inTurn(sites(world, camp, build, stage), placer::problems)
            .thenCompose { wrong -> placer.pathProblems(world, camp.x, camp.z, y - 1, stage, build.land ?: Land.PLAINS, build.levels::getValue).thenApply { wrong.flatten() + it } }
            .thenCompose { wrong -> placer.halfTrees(world, camp.x, camp.z, y - 1).thenApply { wrong + it } }

    private fun <A, B> inTurn(all: List<A>, job: (A) -> CompletableFuture<B>): CompletableFuture<List<B>> =
        all.fold(CompletableFuture.completedFuture(emptyList())) { before, one -> before.thenCompose { done -> job(one).thenApply { done + it } } }

    private companion object {
        val FILES = linkedMapOf(Plot.HOUSE to "house", Plot.SECOND_HOUSE to "small_house", Plot.WELL to "well", Plot.FARM to "farm",
            Plot.SMITHY to "smithy", Plot.STABLE to "stable", Plot.MARKET to "market", Plot.THIRD_HOUSE to "house",
            Plot.TOWN_HALL to "town_hall", Plot.GUARD_HOUSE to "guard_house", Plot.GATE to "gate")
    }
}
