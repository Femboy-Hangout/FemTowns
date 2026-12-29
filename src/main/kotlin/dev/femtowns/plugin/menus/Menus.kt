package dev.femtowns.plugin.menus

import dev.femtowns.plugin.bedrock.BedrockForms
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.concurrent.atomic.AtomicBoolean

/** Shows a [Screen] to a player: a form on Bedrock, a chest menu or a window with a text box on Java. */
class Menus(private val plugin: Plugin, private val forms: BedrockForms) {
    /** From any thread, but not from inside an inventory event. Right away when it can, so one menu turns into the next without a flash. */
    fun open(player: Player, screen: Screen) {
        if (plugin.server.isOwnedByCurrentRegion(player)) show(player, screen)
        else player.scheduler.run(plugin, { show(player, screen) }, null)
    }

    private fun show(player: Player, screen: Screen) {
        val answers = Answers(player)
        if (forms.show(player, screen, answers::take)) return
        when (screen) {
            is TextInput -> {
                // Closing a chest after the window opened would close the window.
                if (player.openInventory.topInventory.holder is ChestMenu) player.closeInventory()
                TextWindow.show(player, screen, answers::take)
            }
            else -> ChestMenu(screen, answers::take).also { answers.chest = it }.open(player)
        }
    }

    /**
     * One screen gives one answer. A double click, or a click and a close together, only counts the first.
     * Forms answer on Geyser's thread, and a chest can't be swapped in the middle of a click, so the answer always
     * waits for the player's next tick.
     */
    private inner class Answers(private val player: Player) {
        private val answered = AtomicBoolean()
        var chest: ChestMenu? = null

        fun take(action: () -> Unit) {
            // A form can still be open while the plugin is reloaded. Its answer is for the old copy, so it counts as closed.
            if (!answered.compareAndSet(false, true) || !plugin.isEnabled) return
            player.scheduler.run(plugin, {
                if (player.isOnline) {
                    try {
                        action()
                    } finally {
                        // Only if nothing else opened. Closing it first would move the mouse back to the middle every time.
                        if (chest != null && player.openInventory.topInventory.holder === chest) player.closeInventory()
                    }
                }
            }, null)
        }
    }
}
