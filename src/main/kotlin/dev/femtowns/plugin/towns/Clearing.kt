package dev.femtowns.plugin.towns

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Build
import dev.femtowns.plugin.buildings.BuildRegistry
import dev.femtowns.plugin.buildings.Construction
import dev.femtowns.plugin.buildings.Plot
import dev.femtowns.plugin.camps.CampRegistry
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * Clearing the yards of a town that was given up, [DAYS] days later. It's saved with the camp, because the town is gone by
 * then. Until it's done the camp isn't for sale, so a new founder can never lose what they built.
 */
class Clearing(
    private val plugin: Plugin,
    private val towns: TownRegistry,
    private val camps: CampRegistry,
    private val builds: BuildRegistry,
    private val construction: Construction,
) : Listener {
    private val working: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** Only when we know how all its yards were. */
    fun isPossible(town: Town) = construction.yards(town.stage).let { it.isNotEmpty() && builds.copies(town.camp).containsAll(it) }

    /** What happens to the yards of a town that's about to be given up. */
    fun decide(town: Town, clear: Boolean): CompletableFuture<Build> = builds.change(town.camp) { build ->
        build.copy(clearing = if (!clear) null else Build.Clearing(
            System.currentTimeMillis() + TimeUnit.DAYS.toMillis(DAYS), town.founder, town.helpers.filter { it.accepted }.mapTo(HashSet()) { it.player },
        ))
    }

    fun of(camp: Int): Build.Clearing? = builds.of(camp).clearing

    /** Camps whose yards [player] can still save. */
    fun askedBy(player: UUID): List<Int> = builds.clearing().filter { it.clearing?.by == player && it.camp !in working && towns.atCamp(it.camp) == null }.map { it.camp }

    /** They changed their mind. */
    fun stop(player: Player, camp: Int) {
        if (camp !in askedBy(player.uniqueId)) return player.sendMessage(Messages.chat("clearing.too-late"))
        builds.change(camp) { if (camp in working) it else it.copy(clearing = null) }.whenComplete { build, error ->
            if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't stop the clearing of camp $camp.", error)
            player.sendMessage(Messages.chat(if (error != null) "town.failed" else if (build.clearing != null) "clearing.too-late" else "clearing.stopped"))
        }
    }

    /** Only for tests: as if [days] went by. */
    fun skip(camp: Int, days: Int): CompletableFuture<Build> =
        builds.change(camp) { build -> build.copy(clearing = build.clearing?.let { it.copy(at = it.at - TimeUnit.DAYS.toMillis(days.toLong())) }) }

    /** Every minute. */
    fun check() {
        for (build in builds.clearing()) {
            val town = towns.atCamp(build.camp)
            // Half given up. The next start or the next minute goes on.
            if (town != null && town.state != Town.State.ACTIVE) continue
            if (town == null) tell(build)
            if (System.currentTimeMillis() < (build.clearing ?: continue).at) continue
            // Giving it up failed after all, so it's still someone's town.
            if (town != null) builds.change(build.camp) { it.copy(clearing = null) } else clear(build.camp)
        }
    }

    /** Helpers hear it once, also when they weren't online. */
    private fun tell(build: Build) {
        val clearing = build.clearing ?: return
        val here = clearing.tell.mapNotNull(plugin.server::getPlayer).ifEmpty { return }
        val camp = camps.get(build.camp) ?: return
        val days = Claiming.daysLeft((clearing.at - System.currentTimeMillis()).coerceAtLeast(0))
        for (player in here) player.sendMessage(Messages.chat("clearing.helper", "x" to camp.x, "z" to camp.z, "days" to days))
        val told = here.mapTo(HashSet()) { it.uniqueId }
        builds.change(build.camp) { now -> now.copy(clearing = now.clearing?.let { it.copy(tell = it.tell - told) }) }
    }

    private fun clear(id: Int) {
        val camp = camps.get(id) ?: return
        val world = plugin.server.getWorld(camp.world) ?: return
        val y = camp.y ?: return
        if (!working.add(id)) return
        // Someone can have changed their mind just now, and that's saved on the same thread.
        builds.change(id) { it }.thenCompose { build ->
            if (build.clearing == null) CompletableFuture.completedFuture(null)
            else construction.clearYards(world, camp, y, build.stage, builds).thenCompose { count ->
                pauseForTest("cleared")
                builds.forgetMarked(id).thenCompose { builds.change(id) { it.copy(clearing = null) } }.thenApply { count }
            }
        }.whenComplete { count, error ->
            working -= id
            if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't clear the yards of camp $id. It tries again in a minute.", error)
            else if (count != null) plugin.logger.info("The yards of camp $id are cleared ($count blocks)")
        }
    }

    /** Who left the game in the cellar of a yard would wake up inside the ground. */
    @EventHandler
    fun join(event: PlayerJoinEvent) {
        val player = event.player
        val at = player.eyeLocation
        if (!at.block.type.isOccluding) return
        val camp = camps.inWorld(at.world.uid).firstOrNull { Plot.at(at.blockX - it.x, at.blockZ - it.z)?.isYard == true } ?: return
        if (builds.copies(camp.id).isNotEmpty()) construction.toFire(player, at.world, camp, camp.y ?: return)
    }

    companion object {
        const val DAYS = 3L
    }
}
