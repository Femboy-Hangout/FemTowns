package dev.femtowns.plugin.camps

import com.mojang.brigadier.Command
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.menus.Pages
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import java.util.Locale

/** `/camps`: a menu with the camps someone has found, with a rough direction. `/camps mute` turns the messages about new ones off. */
class CampsCommand(private val camps: CampRegistry, private val watcher: CampWatcher, private val menus: Menus, private val isTown: (Int) -> Boolean) {
    fun node(): LiteralCommandNode<CommandSourceStack> = Commands.literal("camps")
        .requires { it.sender is Player && it.sender.hasPermission("femtowns.camps") }
        .executes { menu(it.source.sender as Player); Command.SINGLE_SUCCESS }
        .then(Commands.literal("mute").executes {
            val player = it.source.sender as Player
            player.sendMessage(Messages.chat(if (watcher.toggleMute(player)) "camps.muted" else "camps.unmuted"))
            Command.SINGLE_SUCCESS
        })
        .build()

    private fun menu(player: Player, page: Int = 0) {
        if (player.world.environment != World.Environment.NORMAL) return player.sendMessage(Messages.chat("camps.wrong-world"))
        val at = player.location
        val found = camps.inWorld(player.world.uid).filter { it.foundBy != null && !isTown(it.id) }.sortedBy { it.distance(at.x, at.z) }
        val pages = ((found.size + Choices.MOST - 1) / Choices.MOST).coerceAtLeast(1)
        val shown = page.coerceIn(0, pages - 1)
        val muted = watcher.isMuted(player)
        menus.open(player, Choices(
            title = Messages.text("camps.menu-title"),
            text = listOf(Messages.text("camps.menu-heading")) +
                if (found.isEmpty()) listOf(Messages.text("camps.menu-empty"), Messages.text("camps.menu-empty-2"))
                else listOf(Messages.text("camps.menu-count", "count" to found.size), Messages.text("camps.menu-order")),
            icon = Material.CAMPFIRE,
            buttons = found.drop(shown * Choices.MOST).take(Choices.MOST).map { button(player, it) },
            tools = listOf(
                Button(
                    Messages.text(if (muted) "camps.unmute-button" else "camps.mute-button"), if (muted) Material.GRAY_DYE else Material.BELL,
                    Messages.text(if (muted) "camps.unmute-hint" else "camps.mute-hint"),
                ) { watcher.toggleMute(player); menu(player, shown) },
            ),
            pages = Pages(shown, pages) { menu(player, it) },
        ))
    }

    /** Only a rough place, so there's still something to look for. Pressing it puts that in chat, to keep while walking. */
    private fun button(player: Player, camp: Camp): Button {
        val at = player.location
        val direction = Messages.text(Direction.of(camp.x + 0.5 - at.x, camp.z + 0.5 - at.z).key)
        val blocks = Rough.distance(camp.distance(at.x, at.z))?.let { "%,d".format(Locale.ENGLISH, it) }
            ?: return Button(Messages.text("camps.menu-close"), Material.CAMPFIRE, Messages.text("camps.menu-close-hint")) { player.sendMessage(Messages.chat("camps.way-close")) }
        return Button(Messages.text("camps.menu-camp", "direction" to direction), Material.CAMPFIRE, Messages.text("camps.menu-camp-hint", "blocks" to blocks)) {
            player.sendMessage(Messages.chat("camps.way", "direction" to direction, "blocks" to blocks))
        }
    }
}
