package dev.femtowns.plugin.menus

import dev.femtowns.plugin.Messages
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

/**
 * A [Choices] or [Confirm] as a chest, looking like the menus of FemItems: a gray border, what it's about in the middle
 * of the top row, centred rows of up to 7 buttons, and going back, pages and tools in the bottom row.
 */
internal class ChestMenu(screen: Screen, private val answer: (() -> Unit) -> Unit) : InventoryHolder {
    private val actions = HashMap<Int, () -> Unit>()
    private val onClose: (() -> Unit)? = (screen as? Confirm)?.onNo
    private val chest: Inventory

    init {
        val slots = slots(screen)
        val size = size(screen)
        chest = Bukkit.createInventory(this, size, screen.title.colorIfAbsent(NamedTextColor.DARK_PURPLE))
        val border = ItemStack(Material.GRAY_STAINED_GLASS_PANE).also { item -> item.editMeta { it.isHideTooltip = true } }
        for (slot in 0 until size) if (screen is Confirm || slot < 9 || slot >= size - 9 || slot % 9 == 0 || slot % 9 == 8) chest.setItem(slot, border)
        if (screen.text.isNotEmpty()) {
            chest.setItem(TEXT_SLOT, icon((screen as? Choices)?.icon ?: Material.BOOK, screen.text.first(), screen.text.drop(1), NamedTextColor.WHITE))
        }
        for ((slot, button) in slots) {
            val moves = screen is Choices && (button === screen.back || button === screen.previous || button === screen.next)
            val lore = if (moves || screen is Confirm) button.lore else button.lore + listOf(Component.empty(), Messages.text("menu.click"))
            chest.setItem(slot, icon(button.icon, button.label, lore, if (moves) NamedTextColor.YELLOW else NamedTextColor.LIGHT_PURPLE))
            actions[slot] = button.action
        }
        (screen as? Choices)?.facts?.let { facts ->
            facts.forEachIndexed { i, fact -> chest.setItem(9 + 1 + (COLUMNS - facts.size) / 2 + i, icon(fact.icon, fact.text, emptyList(), NamedTextColor.WHITE)) }
        }
        (screen as? Choices)?.pages?.takeIf { it.count > 1 }?.let { pages ->
            val text = Messages.text("menu.page", "page" to pages.page + 1, "pages" to pages.count)
            chest.setItem(size - 5, icon(Material.PAPER, text, emptyList(), NamedTextColor.WHITE))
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
        private const val COLUMNS = 7

        private fun rows(screen: Screen) = if (screen is Choices) ((screen.buttons.size + COLUMNS - 1) / COLUMNS).coerceAtLeast(1) else 1

        /** The rows with buttons, and one above and below them. */
        fun size(screen: Screen): Int = (rows(screen) + 2) * 9

        /** Where everything that can be pressed goes. */
        fun slots(screen: Screen): Map<Int, Button> = when (screen) {
            is Choices -> buildMap {
                screen.buttons.chunked(COLUMNS).forEachIndexed { row, buttons ->
                    val start = (row + 1) * 9 + 1 + (COLUMNS - buttons.size) / 2
                    // Two can't be in the middle next to each other, so they get a gap.
                    val step = if (buttons.size == 2) 2 else 1
                    buttons.forEachIndexed { i, button -> put(start + i * step, button) }
                }
                val bottom = size(screen) - 9
                screen.back?.let { put(bottom, it) }
                screen.previous?.let { put(bottom + 3, it) }
                screen.next?.let { put(bottom + 5, it) }
                screen.tools.forEachIndexed { i, tool -> put(bottom + 9 - screen.tools.size + i, tool) }
            }
            // Far apart, so nobody presses the wrong one.
            is Confirm -> mapOf(
                11 to Button(screen.yes, Material.LIME_WOOL, action = screen.onYes),
                15 to Button(screen.no, Material.RED_WOOL, action = screen.onNo),
            )
            is TextInput -> error("Nobody can type in a chest")
        }
    }
}
