package dev.femtowns.plugin.lands

import me.angeschossen.lands.api.applicationframework.util.ULID
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.Plugin
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level

/** `/femtowns landtest` proves the Lands idea on a test server, for `LandsProofIT`. Has nothing to do with real towns. */
class LandTest(private val plugin: Plugin, private val towns: LandsTowns) : Listener {
    private data class TestTown(val land: String, val world: String, val centre: ChunkPos)

    private val file = File(plugin.dataFolder, "landtest.yml")
    private val byFounder = ConcurrentHashMap<UUID, TestTown>()

    fun start() {
        val yaml = YamlConfiguration.loadConfiguration(file)
        for (key in yaml.getKeys(false)) {
            val section = yaml.getConfigurationSection(key) ?: continue
            byFounder[UUID.fromString(key)] = TestTown(
                section.getString("land")!!, section.getString("world")!!, ChunkPos(section.getInt("x"), section.getInt("z")),
            )
        }
        towns.whenLoaded { plugin.server.onlinePlayers.forEach(::giveAccessSoon) }
    }

    fun command(sender: CommandSender, args: List<String>) {
        if (args.firstOrNull() == "block") return tellBlock(sender, args.drop(1).mapNotNull(String::toIntOrNull))
        val player = args.getOrNull(1)?.let(plugin.server::getPlayerExact) ?: sender as? Player
        if (player == null || args.firstOrNull() !in setOf("create", "status", "delete")) {
            sender.sendRichMessage("<gray>/femtowns landtest create|status|delete [player]")
            return
        }
        when (args.first()) {
            "create" -> player.scheduler.run(plugin, { create(sender, player) }, null)
            "status" -> player.scheduler.run(plugin, { status(sender, player) }, null)
            else -> delete(sender, player)
        }
    }

    /** For the live test: Folia's console doesn't print what `/execute if block` found. */
    private fun tellBlock(sender: CommandSender, at: List<Int>) {
        if (at.size != 3) return say(sender, "landtest block <x> <y> <z>")
        val world = plugin.server.worlds.first()
        plugin.server.regionScheduler.run(plugin, world, at[0] shr 4, at[2] shr 4) { _ ->
            say(sender, "block ${at.joinToString(" ")} is ${world.getBlockAt(at[0], at[1], at[2]).type.key}")
        }
    }

    private fun create(sender: CommandSender, player: Player) {
        if (byFounder.containsKey(player.uniqueId)) return say(sender, "${player.name} already has a test town, delete it first")
        val spot = player.location
        val creating = try {
            towns.create(player, spot, "${player.name}'s Camp")
        } catch (e: RuntimeException) {
            return failed(sender, "create", e)
        }
        creating.whenComplete { id, error ->
            if (error != null) return@whenComplete failed(sender, "create", error)
            byFounder[player.uniqueId] = TestTown(id.toString(), spot.world.name, ChunkPos(spot.blockX shr 4, spot.blockZ shr 4))
            save()
            giveAccessSoon(player)
            say(sender, "created ${towns.describeTown(id)}")
        }
    }

    private fun status(sender: CommandSender, player: Player) {
        val town = byFounder[player.uniqueId]
        say(sender, "status ${player.name}: ${towns.describePlayer(player)} | ${town?.let { towns.describeTown(ULID.fromString(it.land)) } ?: "no test town"}")
    }

    private fun delete(sender: CommandSender, player: Player) {
        val town = byFounder[player.uniqueId] ?: return say(sender, "${player.name} has no test town")
        towns.delete(ULID.fromString(town.land), player.uniqueId).whenComplete { done, error ->
            if (error != null) return@whenComplete failed(sender, "delete", error)
            byFounder.remove(player.uniqueId)
            save()
            val world = plugin.server.getWorld(town.world)
            val left = if (world == null) emptyList() else TownArea.chunks(town.centre).filter { towns.ownerOfChunk(world, it) != "nobody" }
            say(sender, "deleted=$done, chunks still claimed: ${left.size}")
        }
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = giveAccessSoon(event.player)

    /** Lands loads players a little after they join, so this keeps trying for 30 seconds. */
    private fun giveAccessSoon(player: Player) {
        val town = byFounder[player.uniqueId] ?: return
        val tries = AtomicInteger()
        player.scheduler.runAtFixedRate(plugin, { task ->
            val done = runCatching { towns.giveAccess(player, ULID.fromString(town.land), build = true) }
                .onFailure { plugin.logger.log(Level.WARNING, "Couldn't give ${player.name} access to their town", it) }
                .getOrDefault(false)
            if (done) {
                task.cancel()
                say(plugin.server.consoleSender, "access given to ${player.name}")
            } else if (tries.incrementAndGet() >= 60) {
                task.cancel()
                plugin.logger.warning("${player.name} still has no access to their town: Lands hasn't loaded them or the land is gone")
            }
        }, null, 1, 10)
    }

    @Synchronized
    private fun save() {
        val yaml = YamlConfiguration()
        for ((founder, town) in byFounder) {
            yaml.set("$founder.land", town.land)
            yaml.set("$founder.world", town.world)
            yaml.set("$founder.x", town.centre.x)
            yaml.set("$founder.z", town.centre.z)
        }
        yaml.save(file)
    }

    private fun failed(sender: CommandSender, what: String, error: Throwable) {
        val cause = if (error is CompletionException) error.cause ?: error else error
        say(sender, "$what failed: ${cause.message ?: cause.javaClass.simpleName}")
        if (cause !is LandsRefused) plugin.logger.log(Level.WARNING, "Land test $what failed", cause)
    }

    private fun say(to: CommandSender, text: String) = to.sendPlainMessage("[FemTowns] $text")
}
