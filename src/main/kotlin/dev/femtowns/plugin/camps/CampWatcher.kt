package dev.femtowns.plugin.camps

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.key.Key
import org.bukkit.Chunk
import org.bukkit.GameMode
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.AsyncStructureGenerateEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.generator.structure.Structure
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.BoundingBox
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/** Notes new camps, and looks every two seconds whether a player is near one. */
class CampWatcher(private val plugin: FemTownsPlugin, private val camps: CampRegistry, private val folk: CampFolk, private val isTown: (Int) -> Boolean) : Listener {
    private class Nose { var lastSmell = 0L; val visited = HashSet<Int>() }

    private val noses = ConcurrentHashMap<UUID, Nose>()
    private val mutedKey = NamespacedKey(plugin, "camps_muted")

    /** Null when the data pack didn't load: camps only exist after a real restart. */
    val structure: Structure? = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE).get(Key.key("femtowns", "camp"))

    fun start() = plugin.server.onlinePlayers.forEach(::watch)

    @EventHandler fun join(event: PlayerJoinEvent) = watch(event.player)

    @EventHandler fun quit(event: PlayerQuitEvent) { noses.remove(event.player.uniqueId) }

    /** Chunks with a piece of a camp that were just made and haven't loaded yet. */
    private val made = ConcurrentHashMap.newKeySet<Triple<UUID, Int, Int>>()

    /** Runs on the threads that make land, so nothing in here may touch the world. The box it tells is only the chunk's. */
    @EventHandler
    fun generating(event: AsyncStructureGenerateEvent) {
        if (event.structure == structure) made += Triple(event.world.uid, event.chunkX, event.chunkZ)
    }

    @EventHandler
    fun loading(event: ChunkLoadEvent) {
        if (made.remove(Triple(event.world.uid, event.chunk.x, event.chunk.z))) noteCamps(event.chunk)
    }

    private fun noteCamps(chunk: Chunk) {
        chunk.getStructures(structure ?: return).forEach { note(chunk.world, it.boundingBox) }
    }

    /** The fire is in the middle, whichever way the camp is turned. */
    private fun note(world: World, box: BoundingBox) =
        camps.note(world.uid, floor((box.minX + box.maxX) / 2).toInt(), floor((box.minZ + box.maxZ) / 2).toInt())

    private fun watch(player: Player) {
        noses[player.uniqueId] = Nose()
        player.scheduler.runAtFixedRate(plugin, { _ -> look(player) }, null, 40, 40)
    }

    private fun look(player: Player) {
        val nose = noses[player.uniqueId] ?: return
        val world = player.world
        val at = player.location
        // In case it wasn't noted while it was made, like land made while the plugin was off.
        noteCamps(player.chunk)

        val camp = camps.inWorld(world.uid).minByOrNull { it.distance(at.x, at.z) } ?: return
        val distance = camp.distance(at.x, at.z)
        if (distance <= FOLK_FROM) folk.visit(camp, world)
        if (player.gameMode == GameMode.SPECTATOR) return
        // Not from a cave far below it.
        if (camp.y != null && at.y < camp.y - 24) return
        if (distance <= FOUND_FROM) {
            val first = nose.visited.add(camp.id)
            if (camps.found(camp.id, player.uniqueId)) announce(player, camp)
            else if (first && !isTown(camp.id)) player.sendMessage(Messages.chat("camps.arrived"))
            return
        }
        // A town isn't something to look for.
        if (isTown(camp.id)) return
        val now = System.currentTimeMillis()
        if (distance > plugin.settings.camps.smellDistance || camp.id in nose.visited || now - nose.lastSmell < SMELL_EVERY) return
        nose.lastSmell = now
        player.sendActionBar(Messages.text("camps.smell", "direction" to direction(camp.x - at.x, camp.z - at.z)))
    }

    private fun announce(finder: Player, camp: Camp) {
        finder.sendMessage(Messages.chat("camps.you-found"))
        finder.sendMessage(Messages.chat("camps.arrived"))
        if (!plugin.settings.camps.announceFound) return
        val spawn = finder.world.spawnLocation
        val message = Messages.chat("camps.found", "player" to finder.name, "direction" to direction(camp.x - spawn.x, camp.z - spawn.z))
        for (player in plugin.server.onlinePlayers) {
            if (player.uniqueId != finder.uniqueId) player.scheduler.run(plugin, { _ -> if (!isMuted(player)) player.sendMessage(message) }, null)
        }
    }

    private fun direction(dx: Double, dz: Double) = Messages.text(Direction.of(dx, dz).key)

    fun isMuted(player: Player) = player.persistentDataContainer.has(mutedKey, PersistentDataType.BOOLEAN)

    /** True when the messages are off now. */
    fun toggleMute(player: Player): Boolean {
        val data = player.persistentDataContainer
        if (isMuted(player)) { data.remove(mutedKey); return false }
        data.set(mutedKey, PersistentDataType.BOOLEAN, true)
        return true
    }

    private companion object {
        /** Far enough that the villagers are there before anyone sees the camp. */
        const val FOLK_FROM = 96.0
        const val FOUND_FROM = 20.0
        const val SMELL_EVERY = 20_000L
    }
}
