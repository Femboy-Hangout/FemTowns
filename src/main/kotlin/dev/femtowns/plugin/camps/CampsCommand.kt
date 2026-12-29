package dev.femtowns.plugin.camps

import com.mojang.brigadier.Command
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.femtowns.plugin.Messages
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.World
import org.bukkit.entity.Player

/** `/camps`: the camps someone has found, with a rough direction. `/camps mute` turns the messages about new ones off. */
class CampsCommand(private val camps: CampRegistry, private val watcher: CampWatcher) {
    fun node(): LiteralCommandNode<CommandSourceStack> = Commands.literal("camps")
        .requires { it.sender is Player && it.sender.hasPermission("femtowns.camps") }
        .executes { list(it.source.sender as Player); Command.SINGLE_SUCCESS }
        .then(Commands.literal("mute").executes {
            val player = it.source.sender as Player
            player.sendMessage(Messages.chat(if (watcher.toggleMute(player)) "camps.muted" else "camps.unmuted"))
            Command.SINGLE_SUCCESS
        })
        .build()

    private fun list(player: Player) {
        if (player.world.environment != World.Environment.NORMAL) return player.sendMessage(Messages.chat("camps.wrong-world"))
        val at = player.location
        val found = camps.inWorld(player.world.uid).filter { it.foundBy != null }.sortedBy { it.distance(at.x, at.z) }
        if (found.isEmpty()) return player.sendMessage(Messages.chat("camps.list-empty"))
        player.sendMessage(Messages.chat("camps.list-header", "count" to found.size))
        for (camp in found.take(MOST_SHOWN)) {
            val direction = Messages.text(Direction.of(camp.x + 0.5 - at.x, camp.z + 0.5 - at.z).key)
            val blocks = Rough.distance(camp.distance(at.x, at.z))
            player.sendMessage(
                if (blocks == null) Messages.text("camps.list-close")
                else Messages.text("camps.list-line", "direction" to direction, "blocks" to "%,d".format(java.util.Locale.ENGLISH, blocks)),
            )
        }
    }

    private companion object { const val MOST_SHOWN = 8 }
}
