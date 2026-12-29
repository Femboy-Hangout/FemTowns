package dev.femtowns.plugin.lands

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.camps.CampRegistry
import me.angeschossen.lands.api.events.ChunkPreClaimEvent
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Keeps the land around a camp free, or someone could claim it so it can never become a town. */
class CampClaims(private val camps: CampRegistry) : Listener {
    private val lastTold = ConcurrentHashMap<UUID, Long>()

    @EventHandler(ignoreCancelled = true)
    fun claiming(event: ChunkPreClaimEvent) {
        val world = event.world.world.uid
        if (camps.inWorld(world).none { it.needsChunk(event.x, event.z, TownArea.RADIUS) }) return
        event.isCancelled = true
        // Creating a land asks for several chunks at once.
        val player = event.landPlayer?.player ?: return
        val now = System.currentTimeMillis()
        val told = lastTold.put(player.uniqueId, now)
        if (told == null || now - told > 2000) player.sendMessage(Messages.chat("camps.no-claim"))
    }

    @EventHandler
    fun quit(event: PlayerQuitEvent) {
        lastTold.remove(event.player.uniqueId)
    }
}
