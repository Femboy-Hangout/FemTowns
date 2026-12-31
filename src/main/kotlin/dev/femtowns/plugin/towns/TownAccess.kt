package dev.femtowns.plugin.towns

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.lands.LandsTowns
import me.angeschossen.lands.api.applicationframework.util.ULID
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level

/** Lets founders and helpers into their town's land. Lands forgets that when they leave or the server stops, so it's given again on every join. */
class TownAccess(private val plugin: Plugin, private val towns: TownRegistry, private val lands: LandsTowns, private val claiming: Claiming) : Listener {
    fun start() = plugin.server.onlinePlayers.forEach(::giveSoon)

    @EventHandler
    fun join(event: PlayerJoinEvent) {
        val player = event.player
        seen(player)
        giveSoon(player)
        val invites = towns.invitesOf(player.uniqueId)
        // After the join messages of everything else.
        if (invites.isNotEmpty()) player.scheduler.runDelayed(plugin, { invites.forEach { player.sendMessage(Messages.chat("town.helper.invited", "player" to it.founderName, "town" to it.name)) } }, null, 60)
    }

    @EventHandler fun quit(event: PlayerQuitEvent) = seen(event.player)

    private fun seen(player: Player) {
        for (town in towns.foundedBy(player.uniqueId)) towns.change(town.id) { it.copy(seenAt = System.currentTimeMillis(), founderName = if (it.isFounder(player.uniqueId)) player.name else it.founderName) }
    }

    /** Lands loads players a little after they join, so this keeps trying for 30 seconds. */
    fun giveSoon(player: Player) {
        val id = player.uniqueId
        if (towns.foundedBy(id).isEmpty() && towns.helpedBy(id).isEmpty()) return
        val tries = AtomicInteger()
        player.scheduler.runAtFixedRate(plugin, { task ->
            val mine = towns.foundedBy(id) + towns.helpedBy(id)
            val waiting = mine.filterNot { town -> runCatching { give(player, town) }.onFailure { if (tries.get() == 0) plugin.logger.log(Level.WARNING, "Couldn't let ${player.name} into ${town.name}", it) }.getOrDefault(false) }
            if (waiting.isEmpty()) task.cancel()
            else if (tries.incrementAndGet() >= 60) {
                task.cancel()
                plugin.logger.warning("${player.name} can't get into ${waiting.joinToString { it.name }}: Lands hasn't loaded them, or the land is gone. Try /femtowns repair.")
            }
        }, null, 1, 10)
    }

    private fun give(player: Player, town: Town): Boolean {
        val land = town.land?.let { ULID.fromString(it) }
        if (land != null && lands.exists(land)) return lands.giveAccess(player, land, build = town.stage > 1)
        // It tries again by itself, and then the land is there.
        if (town.isFounder(player.uniqueId)) claiming.remakeLand(town, player)
        return false
    }

    fun take(town: Town, player: UUID) { town.land?.let { lands.removeAccess(ULID.fromString(it), player) } }

    fun hasLand(town: Town) = town.land?.let { lands.exists(ULID.fromString(it)) } == true

    fun rename(town: Town) { town.land?.let { lands.setTitle(ULID.fromString(it), town.name) } }
}
