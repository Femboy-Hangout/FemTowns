package dev.femtowns.plugin.menus

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

/** A [Choices] or [Confirm] as a chest: the text on a book in the middle of the top row, the buttons below it. */
internal class ChestMenu(screen: Screen, private val answer: (() -> Unit) -> Unit) : InventoryHolder {
    private val actions = HashMap<Int, () -> Unit>()
    private val onClose: (() -> Unit)?
    private val chest: Inventory

    init {
        val buttons = when (screen) {
            is Choices -> screen.buttons
            is Confirm -> listOf(
                Button(screen.yes, Material.LIME_WOOL, action = screen.onYes),
                Button(screen.no, Material.RED_WOOL, action = screen.onNo),
            )
            is TextInput -> error("Nobody can type in a chest")
        }
        onClose = (screen as? Confirm)?.onNo
        val slots = buttonSlots(buttons.size)
        chest = Bukkit.createInventory(this, (slots.last() / 9 + 1) * 9, screen.title.colorIfAbsent(NamedTextColor.DARK_PURPLE))
        if (screen.text.isNotEmpty()) chest.setItem(TEXT_SLOT, icon(Material.BOOK, screen.text.first(), screen.text.drop(1), NamedTextColor.WHITE))
        buttons.zip(slots) { button, slot ->
            chest.setItem(slot, icon(button.icon, button.label, listOfNotNull(button.hint), NamedTextColor.LIGHT_PURPLE))
            actions[slot] = button.action
        }
    }

    override fun getInventory(): Inventory = chest

    fun open(player: Player) {
        player.openInventory(chest)
    }

    private fun icon(material: Material, name: Component, lore: List<Component>, color: TextColor) = ItemStack(material).also { item ->
        item.editMeta { meta ->
            meta.displayName(name.colorIfAbsent(color).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
            meta.lore(lore.map { it.colorIfAbsent(NamedTextColor.GRAY).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) })
            meta.addItemFlags(*ItemFlag.entries.toTypedArray())
        }
    }

    /** Nothing can be taken out of or put into a menu, also when another plugin allows the click. */
    object Clicks : Listener {
        @EventHandler(priority = EventPriority.HIGHEST)
        fun onClick(event: InventoryClickEvent) {
            val menu = event.view.topInventory.holder as? ChestMenu ?: return
            event.isCancelled = true
            menu.actions[event.rawSlot]?.let(menu.answer)
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        fun onDrag(event: InventoryDragEvent) {
            if (event.view.topInventory.holder is ChestMenu) event.isCancelled = true
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            // Only when the player closed it: another menu opening on top isn't a "no".
            if (event.reason != InventoryCloseEvent.Reason.PLAYER) return
            val menu = event.view.topInventory.holder as? ChestMenu ?: return
            menu.onClose?.let(menu.answer)
        }
    }

    companion object {
        const val TEXT_SLOT = 4

        /** Up to 7 buttons sit in the middle of the third row, more fill the rows from the second on. */
        fun buttonSlots(count: Int): List<Int> = when {
            count == 2 -> listOf(20, 24)
            count <= 7 -> (0 until count).map { 18 + (9 - count) / 2 + it }
            else -> (0 until count).map { 9 + it }
        }
    }
}
