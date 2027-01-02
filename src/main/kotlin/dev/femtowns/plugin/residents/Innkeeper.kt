package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.economy.Purchase
import dev.femtowns.plugin.economy.buy
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.storage.saveNow
import dev.femtowns.plugin.towns.TownRegistry
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import java.util.logging.Level

/** A warm meal, eaten on the spot. It fills you up and does something for a while. One an hour, in any town. */
class Innkeeper(private val plugin: Plugin, private val towns: TownRegistry, private val menus: Menus, private val money: Money, private val settings: () -> Settings.Inn) : Listener {
    private val ateKey = NamespacedKey(plugin, "ate")
    private val fullKey = NamespacedKey(plugin, "full-until")

    /** [minutes] in a normal town. In a Market Town it's twice as long. */
    private enum class Meal(val stage: Int, val icon: Material, val label: String, val hint: String, val effect: PotionEffectType?, val times: Int) {
        STEW(1, Material.RABBIT_STEW, "inn.stew", "inn.stew-hint", PotionEffectType.SPEED, 1),
        BREAKFAST(2, Material.COOKED_PORKCHOP, "inn.breakfast", "inn.breakfast-hint", PotionEffectType.HASTE, 1),
        PIE(3, Material.PUMPKIN_PIE, "inn.pie", "inn.pie-hint", null, 2),
    }

    private fun say(player: Player, key: String, vararg values: Pair<String, Any>) = player.sendMessage(Messages.text(key, *values))

    /** Minutes until they can eat again, or null. */
    private fun wait(player: Player): Long? {
        val left = (player.persistentDataContainer.get(ateKey, PersistentDataType.LONG) ?: return null) + settings().wait * 60_000L - System.currentTimeMillis()
        return if (left > 0) (left + 59_999) / 60_000 else null
    }

    private fun minutes(meal: Meal, stage: Int) = settings().minutes * meal.times * if (stage >= 4) 2 else 1

    fun open(player: Player, id: Int) {
        val town = towns.get(id) ?: return say(player, "inn.closed")
        if (town.isPaused) return say(player, "inn.closed")
        wait(player)?.let { return say(player, "inn.wait", "minutes" to it) }
        menus.open(player, Choices(
            title = Messages.text("inn.title"),
            text = listOf(Messages.text("inn.hello"), Messages.text("inn.hello-2", "price" to money.format(settings().price))),
            icon = Material.CAMPFIRE,
            buttons = Meal.entries.filter { it.stage <= town.stage }.map { meal ->
                Button(Messages.text(meal.label), meal.icon, Messages.text(meal.hint, "minutes" to minutes(meal, town.stage))) { eat(player, id, meal) }
            },
        ))
    }

    private fun eat(player: Player, id: Int, meal: Meal) {
        val town = towns.get(id)?.takeIf { !it.isPaused && it.stage >= meal.stage } ?: return say(player, "inn.closed")
        wait(player)?.let { return say(player, "inn.wait", "minutes" to it) }
        val price = settings().price
        val minutes = minutes(meal, town.stage)
        val serve: () -> Unit = {
            val now = System.currentTimeMillis()
            player.persistentDataContainer.set(ateKey, PersistentDataType.LONG, now)
            player.foodLevel = 20
            player.saturation = 20f
            if (meal.effect != null) player.addPotionEffect(PotionEffect(meal.effect, minutes * 60 * 20, 0))
            else player.persistentDataContainer.set(fullKey, PersistentDataType.LONG, now + minutes * 60_000L)
        }
        val result = if (price == 0) Purchase.DONE.also { serve() }
        else money.buy(player.uniqueId, price, { plugin.logger.log(Level.SEVERE, "The innkeeper couldn't serve ${player.name}.", it) }, serve)
        when (result) {
            Purchase.DONE -> {
                player.saveNow(plugin.logger)
                player.playSound(Sound.sound(Key.key("entity.player.burp"), Sound.Source.NEUTRAL, 1f, 1f))
                say(player, "inn.done", "minutes" to minutes)
            }
            Purchase.TOO_LITTLE -> say(player, "inn.too-little", "price" to money.format(price))
            Purchase.NOT_WORKING -> say(player, "smith.no-economy")
            Purchase.FAILED -> say(player, "smith.failed")
            Purchase.FAILED_AND_NOT_REFUNDED -> {
                plugin.logger.severe("${player.name} (${player.uniqueId}) paid the innkeeper $price for nothing and couldn't be refunded. Give it back by hand.")
                say(player, "smith.not-refunded", "price" to money.format(price))
            }
        }
    }

    /** After a hearty pie they don't get hungry for a while. */
    @EventHandler(ignoreCancelled = true)
    fun hungry(event: FoodLevelChangeEvent) {
        val player = event.entity as? Player ?: return
        val until = player.persistentDataContainer.get(fullKey, PersistentDataType.LONG) ?: return
        if (System.currentTimeMillis() >= until) player.persistentDataContainer.remove(fullKey)
        else if (event.foodLevel < player.foodLevel) event.isCancelled = true
    }
}
