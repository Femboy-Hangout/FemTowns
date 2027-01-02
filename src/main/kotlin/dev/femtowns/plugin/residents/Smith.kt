package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.economy.Purchase
import dev.femtowns.plugin.economy.buy
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.storage.saveNow
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.logging.Level
import java.util.logging.Logger

/** Repairs what a player holds, for money. Enchantments, the name and what an anvil asks later stay as they were. */
@Suppress("UnstableApiUsage")
class Smith(private val menus: Menus, private val money: Money, private val logger: Logger, private val prices: () -> RepairPrices) {
    /** On the player's own thread. [discount] is in percent. [isOpen] is asked again when they pay. */
    fun open(player: Player, discount: Int = 0, isOpen: () -> Boolean = { true }) {
        if (!isOpen()) return player.sendMessage(Messages.text("smith.closed"))
        val item = player.inventory.itemInMainHand
        val problem = when {
            item.isEmpty -> "smith.empty-hand"
            !canWear(item) -> "smith.cant-repair"
            damage(item) == 0 -> "smith.not-worn"
            money.name == null -> "smith.no-economy"
            else -> null
        }
        if (problem != null) return player.sendMessage(Messages.text(problem))

        val max = maxDamage(item)
        val price = RepairPrices.price(prices().full(item.type.name, isCustom(item), hasOwnRepairItem(item)), damage(item), max, discount)
        val seen = item.clone()
        menus.open(player, Confirm(
            title = Messages.text("smith.title"),
            text = listOf(
                Messages.text("smith.question", "item" to item.effectiveName()),
                Messages.text("smith.uses-left", "left" to max - damage(item), "most" to max),
                Messages.text("smith.price", "price" to money.format(price)),
                Messages.text("smith.keeps"),
            ),
            yes = Messages.text("smith.yes-button", "price" to money.format(price)),
            no = Messages.text("smith.no-button"),
            onYes = { if (isOpen()) repair(player, seen, price) else player.sendMessage(Messages.text("smith.closed")) },
        ))
    }

    private fun repair(player: Player, seen: ItemStack, price: Int) {
        // The question can have been open for a long time, so it has to be exactly the item the price was for.
        val item = player.inventory.itemInMainHand
        if (item != seen) return player.sendMessage(Messages.text("smith.changed"))
        val result = money.buy(player.uniqueId, price, { logger.log(Level.SEVERE, "The smith couldn't repair something.", it) }) {
            val repaired = item.clone()
            repaired.setData(DataComponentTypes.DAMAGE, 0)
            player.inventory.setItemInMainHand(repaired)
        }
        when (result) {
            Purchase.DONE -> {
                player.saveNow(logger)
                player.playSound(Sound.sound(Key.key("block.smithing_table.use"), Sound.Source.NEUTRAL, 1f, 1f))
                player.sendMessage(Messages.text("smith.done", "item" to seen.effectiveName(), "price" to money.format(price)))
            }
            Purchase.TOO_LITTLE -> player.sendMessage(Messages.text("smith.too-little", "price" to money.format(price)))
            Purchase.NOT_WORKING -> player.sendMessage(Messages.text("smith.no-economy"))
            Purchase.FAILED -> player.sendMessage(Messages.text("smith.failed"))
            Purchase.FAILED_AND_NOT_REFUNDED -> {
                logger.severe("${player.name} (${player.uniqueId}) paid the smith $price for nothing and couldn't be refunded. Give it back by hand.")
                player.sendMessage(Messages.text("smith.not-refunded", "price" to money.format(price)))
            }
        }
    }

    private fun canWear(item: ItemStack) = item.amount == 1 && maxDamage(item) > 0 && !item.hasData(DataComponentTypes.UNBREAKABLE)

    /** From the item, not its type: custom gear has its own. */
    private fun maxDamage(item: ItemStack): Int = item.getData(DataComponentTypes.MAX_DAMAGE) ?: 0

    private fun damage(item: ItemStack): Int = item.getData(DataComponentTypes.DAMAGE) ?: 0

    /** An item with only a skin on it has another key, so it stays what it was. */
    private fun isCustom(item: ItemStack) = item.persistentDataContainer.has(FEMITEMS_ITEM, PersistentDataType.STRING)

    /** FemItems takes the normal repair item off gear that has its own (`repair-with`). A bow never had one, so that doesn't count. */
    private fun hasOwnRepairItem(item: ItemStack) =
        item.type.getDefaultData(DataComponentTypes.REPAIRABLE) != null && !item.hasData(DataComponentTypes.REPAIRABLE)

    private companion object {
        val FEMITEMS_ITEM = NamespacedKey("femitems", "item")
    }
}
