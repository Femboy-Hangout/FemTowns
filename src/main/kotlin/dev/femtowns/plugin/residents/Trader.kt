package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.towns.TownRegistry
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.inventory.ItemStack
import java.time.LocalDate

/** Sells what a town has this week, to everyone who visits. */
class Trader(
    private val towns: TownRegistry, private val sales: Sales, private val selling: Selling, private val menus: Menus, private val money: Money, private val goods: () -> Goods,
) : Listener {
    private fun monday() = Goods.monday(LocalDate.now())

    private fun say(player: Player, key: String, vararg values: Pair<String, Any>) = player.sendMessage(Messages.text(key, *values))

    private fun name(offer: Offer): Component = Messages.text("trader.good", "count" to offer.good.amount, "item" to ItemStack(offer.item).effectiveName())

    /** Null when they're told why not. A menu can stay open past Sunday, so this is asked every time. */
    private fun town(player: Player, id: Int): Town? {
        val town = towns.get(id) ?: return null.also { say(player, "trader.gone") }
        if (town.isPaused) return null.also { say(player, "trader.paused") }
        return town
    }

    fun open(player: Player, id: Int) {
        val town = town(player, id) ?: return
        val rules = goods()
        val week = monday()
        val offers = rules.offers(id, week, town.stage)
        if (offers.isEmpty()) return say(player, "trader.nothing")
        menus.open(player, Choices(
            title = Messages.text("trader.title"),
            text = listOf(Messages.text("trader.hello", "town" to town.name), Messages.text("trader.hello-2")),
            icon = Material.EMERALD,
            buttons = offers.take(Choices.MOST).map { offer ->
                val left = sales.left(id, week, offer.good, rules.stockOf(offer.good))
                val more = minOf(left, rules.mostFor(offer.good) - sales.bought(id, week, offer.good, player.uniqueId))
                val hint = when {
                    left == 0 -> Messages.text("trader.sold-out")
                    more <= 0 -> Messages.text("trader.had-enough")
                    else -> Messages.text("trader.price-and-left", "price" to money.format(offer.good.price), "left" to left, "more" to more)
                }
                Button(name(offer), offer.item, hint) { ask(player, id, offer) }
            },
        ))
    }

    private fun ask(player: Player, id: Int, offer: Offer) = menus.open(player, Confirm(
        title = Messages.text("trader.title"),
        text = listOf(Messages.text("trader.question", "good" to name(offer), "price" to money.format(offer.good.price)), Messages.text("trader.have", "have" to money.format((money.balance(player.uniqueId) ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()))),
        yes = Messages.text("claim.sure-yes", "price" to money.format(offer.good.price)),
        no = Messages.text("smith.no-button"),
        onNo = { open(player, id) },
        onYes = { buy(player, id, offer) },
    ))

    private fun wares(offer: Offer): Selling.Wares {
        val item = ItemStack(offer.item)
        val full = offer.good.amount / item.maxStackSize
        val rest = offer.good.amount % item.maxStackSize
        return Selling.Wares(name(offer), offer.good.price, (List(full) { item.maxStackSize } + rest).filter { it > 0 }.map { item.asQuantity(it) })
    }

    private fun buy(player: Player, id: Int, offer: Offer) {
        val town = town(player, id) ?: return
        val rules = goods()
        val week = monday()
        if (offer !in rules.offers(id, week, town.stage)) return say(player, "trader.changed")
        selling.sell(player, wares(offer), { sales.begin(id, week, offer, player.uniqueId, rules.stockOf(offer.good), rules.mostFor(offer.good)) }) {
            say(player, "trader.sold", "good" to name(offer), "price" to money.format(offer.good.price))
        }
    }

    /** What they were buying when the server crashed. */
    @EventHandler fun join(event: PlayerJoinEvent) = check(event.player)

    fun check(player: Player) = selling.handOver(player, horses = false, { sale ->
        Material.matchMaterial(sale.item)?.let { wares(Offer(Good(sale.good, listOf(it), sale.amount, 0, false), it)) }
    }, "trader.owed")
}
