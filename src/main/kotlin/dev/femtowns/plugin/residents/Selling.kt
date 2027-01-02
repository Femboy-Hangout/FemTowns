package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.storage.Receipts
import dev.femtowns.plugin.towns.LeftServer
import dev.femtowns.plugin.towns.failForTest
import dev.femtowns.plugin.towns.isStillPaid
import dev.femtowns.plugin.towns.onPlayer
import dev.femtowns.plugin.towns.pauseForTest
import dev.femtowns.plugin.towns.refundAfter
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

/**
 * Selling something so nobody ever pays for nothing or gets it twice, also in a crash: the sale is saved, then it's paid, then they
 * get it together with a receipt, and then the sale is done. Whoever sells it only says what.
 */
class Selling(private val plugin: Plugin, private val sales: Sales, private val money: Money, private val receipts: Receipts) {
    private class NotSold(val key: String) : RuntimeException(key)

    /** What someone buys. [items] and [name] are for one sale. */
    class Wares(val name: Component, val price: Int, val items: List<ItemStack>)

    /** On their own thread. [begin] saves the sale, or says with a text why not. [then] is once they have it. */
    fun sell(player: Player, wares: Wares, begin: () -> CompletableFuture<Pair<Sales.Sale?, String?>>, then: () -> Unit) {
        val price = wares.price
        if (price > 0 && (money.balance(player.uniqueId) ?: return say(player, "smith.no-economy")) < price) return say(player, "trader.too-little")
        var sale: Sales.Sale? = null
        var paidForNothing = false
        begin().thenCompose { (begun, refused) ->
            sale = begun ?: throw NotSold(refused!!)
            pauseForTest("trade-paying")
            plugin.onPlayer(player) {
                if (!fits(player, wares.items)) throw NotSold("trader.no-room")
                if (price > 0) when (money.take(player.uniqueId, price)) {
                    Money.Paid.TOO_LITTLE -> throw NotSold("trader.too-little")
                    Money.Paid.NOT_WORKING -> throw NotSold("smith.no-economy")
                    Money.Paid.YES -> Unit
                }
                pauseForTest("trade-paid")
                try {
                    failForTest("trade-paid")
                    give(player, wares.items)
                } catch (e: Exception) {
                    paidForNothing = price > 0
                    throw e
                }
                receipts.sign(player, receipt(sale!!))
                pauseForTest("trade-given")
            }
        }.whenComplete { _, error ->
            val sold = sale
            if (error == null && sold != null) {
                sales.finish(sold.id).whenComplete { _, failed -> if (failed != null) plugin.logger.log(Level.SEVERE, "Couldn't save that ${player.name} got what they bought.", failed) }
                return@whenComplete then()
            }
            if (sold == null) return@whenComplete refused(player, error)
            // The sale goes first. The other way round they could get it after the next start, and have their money too.
            val off = { sales.cancel(sold.id).whenComplete { _, failed -> if (failed != null) plugin.logger.log(Level.SEVERE, "Couldn't cancel what ${player.name} was buying. They get it at the next start.", failed) } }
            if (!paidForNothing) { off(); return@whenComplete refused(player, error) }
            refundAfter<Unit>(error, plugin.isEnabled, off) {
                if (!money.give(player.uniqueId, price)) plugin.logger.severe("${player.name} (${player.uniqueId}) paid $price in a town for nothing and couldn't be refunded. Give it back by hand.")
            }.whenComplete { _, after -> refused(player, after) }
        }
    }

    private fun refused(player: Player, error: Throwable) {
        val cause = generateSequence(error) { it.cause }.last()
        if (error.isStillPaid) {
            plugin.logger.log(Level.SEVERE, "${player.name} paid for something in a town, but didn't get it. They get it when they join after the next start, so don't refund them.", error)
            if (plugin.isEnabled) say(player, "trader.paid-later")
            return
        }
        if (cause is LeftServer) return
        if (cause !is NotSold) plugin.logger.log(Level.SEVERE, "Couldn't sell something to ${player.name}.", error)
        say(player, (cause as? NotSold)?.key ?: "trader.failed")
    }

    /** What they were buying when the server crashed. [horses] or everything else. [wares] is null when it doesn't exist anymore. */
    fun handOver(player: Player, horses: Boolean, wares: (Sales.Sale) -> Wares?, text: String) {
        for (sale in sales.takeOwed(player.uniqueId, horses)) player.scheduler.runDelayed(plugin, {
            val what = wares(sale)
            if (what != null && !receipts.has(player, receipt(sale))) {
                give(player, what.items)
                receipts.sign(player, receipt(sale))
                player.sendMessage(Messages.text(text, "good" to what.name))
                plugin.logger.warning("${player.name} got the ${sale.amount} ${sale.item} they were buying when the server stopped. If the money was never taken, it was free.")
            }
            sales.finish(sale.id)
        }, { sales.keepOwed(sale) }, 60)
    }

    private fun say(player: Player, key: String) = player.sendMessage(Messages.text(key))

    /** What a sale is called on the [receipts]. The numbers start again once old sales are gone, so the week is in it too. */
    private fun receipt(sale: Sales.Sale) = "${sale.week.toEpochDay()}-${sale.id}"

    /** All [items] are the same kind. */
    private fun fits(player: Player, items: List<ItemStack>): Boolean {
        val item = items.first()
        return player.inventory.storageContents.sumOf { if (it == null || it.isEmpty) item.maxStackSize else if (it.isSimilar(item)) (it.maxStackSize - it.amount).coerceAtLeast(0) else 0 } >= items.sumOf { it.amount }
    }

    private fun give(player: Player, items: List<ItemStack>) {
        for (item in items) player.inventory.addItem(item.clone()).values.forEach { player.world.dropItem(player.location, it) }
    }
}
