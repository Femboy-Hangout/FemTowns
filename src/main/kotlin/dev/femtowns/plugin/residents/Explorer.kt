package dev.femtowns.plugin.residents

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.camps.Direction
import dev.femtowns.plugin.camps.Rough
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.towns.LeftServer
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.towns.TownRegistry
import dev.femtowns.plugin.towns.onPlayer
import dev.femtowns.plugin.towns.pauseForTest
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level

/**
 * Tells you where something is that nobody has seen yet: a direction and a rough distance from the town, once a day. The place is
 * saved before it's paid, so a crash can give a free tip but never takes money for nothing.
 */
class Explorer(
    private val plugin: Plugin, private val towns: TownRegistry, private val camps: CampRegistry, private val tips: Tips, private val menus: Menus, private val money: Money,
    private val settings: () -> Settings.Explorer,
) {
    /** [id] is saved, so it has to stay. [spacing] is how far apart the game puts them, see [StructureSearch]. No cities, strongholds or anything else that's a goal by itself. */
    enum class Kind(val id: String, val stage: Int, val icon: Material, val spacing: Int, vararg val structures: String) {
        SHIPWRECK("shipwreck", 3, Material.OAK_BOAT, 24, "shipwreck", "shipwreck_beached"),
        PORTAL("portal", 3, Material.CRYING_OBSIDIAN, 40, "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle", "ruined_portal_swamp", "ruined_portal_mountain", "ruined_portal_ocean"),
        TEMPLE("temple", 3, Material.CHISELED_SANDSTONE, 32, "desert_pyramid"),
        IGLOO("igloo", 3, Material.SNOW_BLOCK, 32, "igloo"),
        CAMP("camp", 3, Material.CAMPFIRE, 70, "femtowns:camp"),
        MONUMENT("monument", 4, Material.PRISMARINE_BRICKS, 32, "monument"),
        TRAIL_RUINS("trail-ruins", 4, Material.SUSPICIOUS_GRAVEL, 34, "trail_ruins"),
        TRIAL_CHAMBERS("trial-chambers", 4, Material.TRIAL_KEY, 34, "trial_chambers"),
        MANSION("mansion", 4, Material.DARK_OAK_LOG, 80, "mansion");

        val label = "explorer.kind.$id"
    }

    private val search = StructureSearch(plugin)
    /** One search at a time for the whole server, so many people asking at once can't slow it down. */
    private val searching = AtomicBoolean()

    private class NotSold(val key: String) : RuntimeException(key)

    private fun say(player: Player, key: String, vararg values: Pair<String, Any>) = player.sendMessage(Messages.text(key, *values))

    private fun price(kind: Kind) = if (kind.stage >= 4) settings().far else settings().near

    /** Hours until they can ask again, or null. */
    private fun wait(player: Player): Long? {
        val left = (tips.last(player.uniqueId) ?: return null).at + settings().hours * HOUR - System.currentTimeMillis()
        return if (left > 0) (left + HOUR - 1) / HOUR else null
    }

    /** Null when they're told why not. */
    private fun town(player: Player, id: Int): Town? {
        val town = towns.get(id)?.takeIf { it.stage >= STAGE } ?: return null.also { say(player, "trader.gone") }
        if (town.isPaused) return null.also { say(player, "explorer.closed") }
        wait(player)?.let { hours ->
            say(player, "explorer.wait", "hours" to hours)
            tips.last(player.uniqueId)?.let(::describe)?.let(player::sendMessage)
            return null
        }
        return town
    }

    /** From the town and not from where they are, so it stays true. Null when that town is gone. */
    private fun describe(tip: Tips.Tip): Component? {
        val town = towns.get(tip.town) ?: return null
        val fire = camps.get(town.camp) ?: return null
        val kind = Kind.entries.firstOrNull { it.id == tip.kind } ?: return null
        val values = arrayOf<Pair<String, Any>>("place" to Messages.text(kind.label), "town" to town.name)
        val blocks = Rough.distance(fire.distance(tip.x.toDouble(), tip.z.toDouble())) ?: return Messages.text("explorer.tip-close", *values)
        return Messages.text(
            "explorer.tip", *values, "blocks" to "%,d".format(Locale.ENGLISH, blocks),
            "direction" to Messages.text(Direction.of(tip.x - fire.x.toDouble(), tip.z - fire.z.toDouble()).key),
        )
    }

    fun open(player: Player, id: Int) {
        val town = town(player, id) ?: return
        menus.open(player, Choices(
            title = Messages.text("explorer.title"),
            text = listOf(Messages.text("explorer.hello"), Messages.text("explorer.hello-2")),
            icon = Material.COMPASS,
            buttons = Kind.entries.filter { it.stage <= town.stage }.map { kind ->
                Button(Messages.text(kind.label), kind.icon, Messages.text("explorer.price", "price" to money.format(price(kind)))) { ask(player, id, kind) }
            },
        ))
    }

    private fun ask(player: Player, id: Int, kind: Kind) {
        val price = price(kind)
        menus.open(player, Confirm(
            title = Messages.text("explorer.title"),
            text = listOf(
                Messages.text("explorer.question", "place" to Messages.text(kind.label), "price" to money.format(price)), Messages.text("explorer.only-when-found"),
                Messages.text("trader.have", "have" to money.format((money.balance(player.uniqueId) ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())),
            ),
            yes = Messages.text("claim.sure-yes", "price" to money.format(price)),
            no = Messages.text("smith.no-button"),
            onNo = { open(player, id) },
            onYes = { look(player, id, kind, price) },
        ))
    }

    private fun look(player: Player, id: Int, kind: Kind, price: Int) {
        val town = town(player, id) ?: return
        if (town.stage < kind.stage || price != price(kind)) return say(player, "trader.changed")
        if ((money.balance(player.uniqueId) ?: return say(player, "smith.no-economy")) < price) return say(player, "trader.too-little")
        val fire = camps.get(town.camp) ?: return say(player, "trader.gone")
        val world = plugin.server.getWorld(fire.world) ?: return say(player, "trader.gone")
        val registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE)
        val structures = kind.structures.mapNotNull { registry.get(Key.key(it)) }
        if (structures.isEmpty()) return say(player, "explorer.nothing")
        if (!searching.compareAndSet(false, true)) return say(player, "explorer.busy")
        say(player, "explorer.looking")
        var saved: Tips.Tip? = null
        search.find(world, fire.x, fire.z, structures, kind.spacing, settings().blocks) { x, z -> tips.isGiven(id, x, z) }
            .thenCompose { result ->
                val where = result.place?.let { (x, z) -> "$x $z" } ?: "nothing"
                plugin.logger.info("${player.name} asked the explorer of ${town.name} for ${kind.id}: $where. Looked ${result.looked} times, at most ${result.longest} ms in one tick.")
                val (x, z) = result.place ?: throw NotSold("explorer.nothing")
                tips.add(id, player.uniqueId, kind.id, x, z, System.currentTimeMillis())
            }
            .thenCompose { tip ->
                saved = tip ?: throw NotSold("trader.failed")
                pauseForTest("tip-paying")
                plugin.onPlayer(player) {
                    if (price > 0) when (money.take(player.uniqueId, price)) {
                        Money.Paid.TOO_LITTLE -> throw NotSold("trader.too-little")
                        Money.Paid.NOT_WORKING -> throw NotSold("smith.no-economy")
                        Money.Paid.YES -> Unit
                    }
                    // From here it stays, whatever happens: they paid for it.
                    saved = null
                    say(player, "explorer.found")
                    describe(tip)?.let(player::sendMessage)
                }
            }
            .handle { _, error -> error }
            .thenCompose { error -> (saved?.let(tips::remove) ?: CompletableFuture.completedFuture<Void>(null)).handle { _, _ -> error } }
            .thenAccept { error ->
                searching.set(false)
                val cause = generateSequence(error) { it.cause }.lastOrNull() ?: return@thenAccept
                if (cause is LeftServer) return@thenAccept
                if (cause !is NotSold) plugin.logger.log(Level.SEVERE, "The explorer couldn't find something for ${player.name}.", error)
                say(player, (cause as? NotSold)?.key ?: "trader.failed")
            }
    }

    companion object {
        const val STAGE = 3
        private const val HOUR = 3_600_000L
    }
}
