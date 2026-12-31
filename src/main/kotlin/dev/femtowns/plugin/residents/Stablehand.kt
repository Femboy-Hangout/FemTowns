package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.towns.TownRegistry
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Horse
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.time.LocalDate
import java.util.UUID

/**
 * Sells the three horses in the stable: new ones every Monday, and one a week for everyone. You get it as an item and let it out
 * where you want. A horse is saved with the land and money with the player, so after a crash only an item can be put right.
 */
@Suppress("UnstableApiUsage")
class Stablehand(
    private val plugin: Plugin, private val towns: TownRegistry, private val sales: Sales, private val selling: Selling, private val menus: Menus, private val money: Money,
    private val settings: () -> Settings.Stable, private val onSold: (Town) -> Unit,
) : Listener {
    private val horseKey = NamespacedKey(plugin, "horse")

    private fun monday() = Goods.monday(LocalDate.now())

    private fun say(player: Player, key: String, vararg values: Pair<String, Any>) = player.sendMessage(Messages.text(key, *values))

    /** The horse in this stall now, or null once it's sold. */
    fun inStall(town: Int, stall: Int): Mount? = monday().let { week -> if (sales.isHorseSold(town, week, stall)) null else Mount.of(town, week, stall) }

    private fun town(player: Player, id: Int): Town? {
        val town = towns.get(id)?.takeIf { it.stage >= STAGE } ?: return null.also { say(player, "trader.gone") }
        if (town.isPaused) return null.also { say(player, "stable.closed") }
        return town
    }

    private fun name(mount: Mount) = Messages.text("stable.horse", "colour" to Messages.text(colour(mount.colour)))

    private fun about(mount: Mount) = Messages.text("stable.about", "hearts" to mount.hearts, "speed" to mount.blocksPerSecond, "jump" to mount.height)

    fun open(player: Player, id: Int) {
        val town = town(player, id) ?: return
        val free = town.isFounder(player.uniqueId) && !sales.hadGift(player.uniqueId)
        val horses = Mount.STALLS.mapNotNull { stall -> inStall(id, stall)?.let { stall to it } }
        if (horses.isEmpty() && !free) return say(player, "stable.sold-out")
        menus.open(player, Choices(
            title = Messages.text("stable.title"),
            text = listOf(Messages.text("stable.hello", "town" to town.name), Messages.text(if (sales.horsesOf(player.uniqueId, monday()) > 0) "stable.had-one" else "stable.hello-2")),
            icon = Material.SADDLE,
            buttons = listOfNotNull(if (free) Button(Messages.text("stable.free-button"), Material.GOLDEN_CARROT, Messages.text("stable.free-hint")) { ask(player, id, Mount.GIFT) } else null) + horses.map { (stall, mount) ->
                Button(name(mount), Material.SADDLE, Messages.text("stable.price", "price" to money.format(price(stall))), listOf(about(mount), Messages.text("stable.price", "price" to money.format(price(stall))))) { ask(player, id, stall) }
            },
        ))
    }

    private fun price(stall: Int) = if (stall == Mount.GIFT) 0 else settings().prices[stall - 1]

    /** The founder's free one is always the same, whenever they take it. */
    private fun mount(town: Int, week: LocalDate, stall: Int) = Mount.of(town, if (stall == Mount.GIFT) LocalDate.EPOCH else week, stall)

    /** One horse with everything about it. [stall] can be clicked directly too. */
    fun ask(player: Player, id: Int, stall: Int) {
        town(player, id) ?: return
        if (stall != Mount.GIFT && inStall(id, stall) == null) return say(player, "stable.gone")
        val week = monday()
        val mount = mount(id, week, stall)
        val price = price(stall)
        menus.open(player, Confirm(
            title = Messages.text("stable.title"),
            text = listOfNotNull(
                name(mount), about(mount),
                if (price == 0) Messages.text("stable.free-hint") else Messages.text("stable.question", "price" to money.format(price)),
                if (price == 0) null else Messages.text("trader.have", "have" to money.format((money.balance(player.uniqueId) ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())),
                Messages.text("stable.as-item"),
            ),
            yes = if (price == 0) Messages.text("stable.take") else Messages.text("claim.sure-yes", "price" to money.format(price)),
            no = Messages.text("smith.no-button"),
            onNo = { open(player, id) },
            onYes = { buy(player, id, week, stall, price) },
        ))
    }

    private fun buy(player: Player, id: Int, week: LocalDate, stall: Int, price: Int) {
        val town = town(player, id) ?: return
        if (week != monday() || price != price(stall)) return say(player, "trader.changed")
        if (stall == Mount.GIFT && !town.isFounder(player.uniqueId)) return say(player, "town.gone")
        val mount = mount(id, week, stall)
        selling.sell(player, wares(mount, price), { sales.beginHorse(id, week, stall, player.uniqueId) }) {
            player.sendMessage(Messages.text("stable.sold"))
            onSold(town)
        }
    }

    private fun wares(mount: Mount, price: Int) = Selling.Wares(name(mount), price, listOf(item(mount)))

    /** Looks like a spawn egg. Underneath it's something you can't craft with, use up or feed to anything. */
    private fun item(mount: Mount) = ItemStack(Material.MOJANG_BANNER_PATTERN).also { item ->
        item.unsetData(DataComponentTypes.PROVIDES_BANNER_PATTERNS)
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("horse_spawn_egg"))
        item.editMeta { meta ->
            fun plain(text: Component) = text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)
            meta.displayName(plain(name(mount)))
            meta.lore(listOf(plain(about(mount)), plain(Messages.text("stable.how"))))
            // Two that are the same can't be stacked, and then lost with one click.
            meta.persistentDataContainer.set(horseKey, PersistentDataType.STRING, mount.write())
            meta.setMaxStackSize(1)
        }
    }

    // Letting it out.

    @EventHandler(priority = EventPriority.LOW)
    fun using(event: PlayerInteractEvent) {
        val mount = event.item?.persistentDataContainer?.get(horseKey, PersistentDataType.STRING)?.let(Mount::read) ?: return
        if (event.action.isLeftClick) return
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        val hand = event.hand ?: return
        val player = event.player
        val clicked = event.clickedBlock ?: return
        val block = if (clicked.isPassable) clicked else clicked.getRelative(event.blockFace)
        // It's 1.4 wide and 1.6 high.
        val free = (-1..1).all { x -> (-1..1).all { z -> (0..1).all { y -> block.getRelative(x, y, z).let { it.isPassable && !it.isLiquid } } } }
        if (!free) return say(player, "stable.no-room")
        val horse = letOut(player, block.location.add(0.5, 0.0, 0.5), mount)
        // Another plugin can refuse it.
        if (!horse.isValid) return say(player, "stable.not-here")
        player.inventory.setItem(hand, null)
        player.swingHand(hand)
        player.world.playSound(Sound.sound(Key.key("entity.horse.gallop"), Sound.Source.NEUTRAL, 1f, 1f), horse.x, horse.y, horse.z)
        say(player, "stable.out")
    }

    private fun letOut(owner: Player, at: Location, mount: Mount): Horse = at.world.spawn(at, Horse::class.java) { horse ->
        dress(horse, mount)
        horse.setAdult()
        horse.isTamed = true
        horse.owner = owner
        horse.inventory.setSaddle(ItemStack(Material.SADDLE))
    }

    /** They were buying one when the server crashed. */
    @EventHandler fun join(event: PlayerJoinEvent) = check(event.player)

    fun check(player: Player) = selling.handOver(player, horses = true, { sale -> Sales.stall(sale.good)?.let { wares(mount(sale.town, sale.week, it), 0) } }, "stable.owed")

    companion object {
        const val STAGE = 3

        fun colour(colour: Horse.Color) = "stable.colour.${colour.name.lowercase().replace('_', '-')}"

        fun dress(horse: Horse, mount: Mount) {
            horse.color = mount.colour
            horse.style = mount.style
            horse.getAttribute(Attribute.MAX_HEALTH)?.baseValue = mount.health.toDouble()
            horse.health = mount.health.toDouble()
            horse.getAttribute(Attribute.MOVEMENT_SPEED)?.baseValue = mount.speed
            horse.getAttribute(Attribute.JUMP_STRENGTH)?.baseValue = mount.jump
        }
    }
}
