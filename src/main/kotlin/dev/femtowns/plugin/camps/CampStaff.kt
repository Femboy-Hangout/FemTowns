package dev.femtowns.plugin.camps

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Pages
import net.kyori.adventure.text.Component
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Campfire
import org.bukkit.block.data.type.Campfire as CampfireData
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.Locale
import kotlin.math.roundToInt

/** What staff can do with camps, from the commands and from the menu. */
class CampStaff(private val plugin: FemTownsPlugin, private val camps: CampRegistry, private val folk: CampFolk, private val watcher: CampWatcher) {
    fun numbers(): List<Int> = plugin.server.worlds.flatMap { camps.inWorld(it.uid) }.map { it.id }

    fun camp(number: Int): Camp? = camps.get(number)?.takeUnless { it.removed }

    fun counts(): Pair<Int, Int> = plugin.server.worlds.flatMap { camps.inWorld(it.uid) }.let { all -> all.size to all.count { it.foundBy != null } }

    val works get() = watcher.structure != null

    private fun world(camp: Camp): World? = plugin.server.getWorld(camp.world)

    /** Tells [sender] when it doesn't exist, so callers can stop. */
    private fun find(sender: CommandSender, id: Int): Camp? {
        val camp = camps.get(id)?.takeIf { !it.removed && world(it) != null }
        if (camp == null) sender.sendMessage(Messages.chat("admin.camps.unknown", "number" to id))
        return camp
    }

    private fun describe(key: String, camp: Camp) = Messages.text(
        key, "number" to camp.id, "x" to camp.x, "z" to camp.z, "world" to (world(camp)?.name ?: "?"),
        "found" to (plugin.towns?.atCamp(camp.id)?.let { Messages.text("admin.camps.a-town", "town" to it.name) }
            ?: Messages.text(if (camp.foundBy != null) "admin.camps.is-found" else "admin.camps.not-found")),
    )

    /** Puts back who's missing. */
    fun visit(id: Int) { camps.get(id)?.let { camp -> world(camp)?.let { folk.visitNow(camp, it) } } }

    fun list(sender: CommandSender, page: Int) {
        val all = plugin.server.worlds.flatMap { camps.inWorld(it.uid) }
        if (all.isEmpty()) return sender.sendMessage(Messages.chat("admin.camps.none"))
        val pages = (all.size + PAGE - 1) / PAGE
        val shown = page.coerceIn(1, pages)
        sender.sendMessage(Messages.chat("admin.camps.header", "page" to shown, "pages" to pages, "count" to all.size))
        all.drop((shown - 1) * PAGE).take(PAGE).forEach { sender.sendMessage(describe("admin.camps.line", it)) }
    }

    fun info(player: Player) {
        val at = player.location
        val camp = camps.at(player.world.uid, at.blockX, at.blockZ) ?: return player.sendMessage(Messages.chat("admin.camps.not-in-one"))
        player.sendMessage(Messages.chat("admin.camps.here", "camp" to describe("admin.camps.line", camp)))
    }

    fun goTo(player: Player, id: Int) {
        val camp = find(player, id) ?: return
        val world = world(camp) ?: return
        // Loads or even makes the land first, without holding the server up.
        world.getChunkAtAsync(camp.x shr 4, camp.z shr 4).whenComplete { _, error ->
            if (error != null) return@whenComplete player.sendMessage(Messages.chat("admin.camps.cant-go", "number" to id))
            plugin.server.regionScheduler.run(plugin, world, camp.x shr 4, camp.z shr 4) { _ ->
                val y = CampFolk.findFire(world, camp.x, camp.z)
                if (y == null) player.sendMessage(Messages.chat("admin.camps.no-fire", "number" to id))
                else player.teleportAsync(Location(world, camp.x + 2.5, y.toDouble(), camp.z + 2.5, 135f, 10f))
            }
        }
    }

    /**
     * Takes the player to a camp in land nobody has been to, to see how they turn out. Only the land around it is made:
     * the game can work out where camps will be without making what's in between.
     */
    fun findNew(player: Player) {
        val world = player.world
        val structure = watcher.structure ?: return player.sendMessage(Messages.chat("admin.camps.no-data-pack"))
        if (world.environment != World.Environment.NORMAL) return player.sendMessage(Messages.chat("camps.wrong-world"))
        player.sendMessage(Messages.chat("admin.camps.searching"))
        // Each camp is only given once ("unexplored"), so asking again gives the next one.
        val spot = generateSequence { world.locateNearestStructure(player.location, structure, SEARCH, true)?.location }
            .take(MOST_TRIES)
            .firstOrNull { spot -> world.worldBorder.isInside(spot) && camps.inWorld(world.uid).none { it.distance(spot.x, spot.z) < NEAR_START } }
            ?: return player.sendMessage(Messages.chat("admin.camps.none-left"))
        world.getChunkAtAsync(spot.blockX shr 4, spot.blockZ shr 4).whenComplete { _, error ->
            // CampWatcher notes it when the chunk loads.
            plugin.server.globalRegionScheduler.runDelayed(plugin, { _ ->
                val camp = camps.inWorld(world.uid).firstOrNull { it.distance(spot.x, spot.z) < NEAR_START }
                if (error != null || camp == null) return@runDelayed player.sendMessage(Messages.chat("admin.camps.not-made", "x" to spot.blockX, "z" to spot.blockZ))
                player.sendMessage(Messages.chat("admin.camps.found-new", "number" to camp.id))
                goTo(player, camp.id)
            }, 20)
        }
    }

    /** Heights around [at], further than the camp is wide, because the game turns it at random. */
    private fun steepness(world: World, at: Location): Int {
        val steps = -18..18 step 3
        return Rough.steepness(steps.flatMap { dx -> steps.map { dz -> world.getHighestBlockYAt(at.blockX + dx, at.blockZ + dz, HeightMap.OCEAN_FLOOR) } })
    }

    /** Puts a new camp around the player. Unlike in new land the ground isn't shaped, so it asks first when it's uneven. */
    fun spawn(player: Player, anyway: Boolean = false) {
        val at = player.location
        val world = player.world
        if (!works) return player.sendMessage(Messages.chat("admin.camps.no-data-pack"))
        if (world.environment != World.Environment.NORMAL) return player.sendMessage(Messages.chat("camps.wrong-world"))
        if (camps.inWorld(world.uid).any { it.distance(at.x, at.z) < ROOM }) return player.sendMessage(Messages.chat("admin.camps.too-close", "blocks" to ROOM.toInt()))
        val steep = steepness(world, at)
        if (!anyway && steep > MOST_STEEP) return player.sendMessage(Messages.chat("admin.camps.steep", "blocks" to steep))
        plugin.server.globalRegionScheduler.run(plugin) { _ ->
            plugin.server.dispatchCommand(plugin.server.consoleSender, "execute in ${world.key} run place structure femtowns:camp ${at.blockX} ${at.blockY} ${at.blockZ}")
            // Folia places it on another thread, so give it a moment.
            plugin.server.regionScheduler.runDelayed(plugin, at, { _ ->
                val fire = newFire(world, at) ?: return@runDelayed player.sendMessage(Messages.chat("admin.camps.cant-spawn"))
                val camp = camps.note(world.uid, fire.x, fire.z)
                camps.log(player.name, "put camp ${camp.id} at ${camp.x} ${camp.z}")
                plugin.logger.info("${player.name} put camp ${camp.id} at ${camp.x} ${camp.z}")
                player.sendMessage(Messages.chat("admin.camps.spawned", "number" to camp.id))
            }, 20)
        }
    }

    /** The game doesn't note where the place command put something, so look for the fire on its hay. */
    private fun newFire(world: World, near: Location): Block? {
        val chunks = (-2..2).flatMap { dx -> (-2..2).map { dz -> (near.blockX shr 4) + dx to (near.blockZ shr 4) + dz } }
        return chunks.filter { (x, z) -> world.isChunkLoaded(x, z) && plugin.server.isOwnedByCurrentRegion(world, x, z) }
            .flatMap { (x, z) -> world.getChunkAt(x, z).getTileEntities(false).filterIsInstance<Campfire>() }
            .map { it.block }
            .filter { (it.blockData as? CampfireData)?.isSignalFire == true && it.getRelative(BlockFace.DOWN).type == Material.HAY_BLOCK }
            // An old removed camp may have left its fire here.
            .filter { fire -> !camps.isKnown(world.uid, fire.x, fire.z) }
            .minByOrNull { it.location.distanceSquared(near) }
    }

    fun remove(sender: CommandSender, id: Int, confirmed: Boolean) {
        val camp = find(sender, id) ?: return
        plugin.towns?.atCamp(id)?.let { return sender.sendMessage(Messages.chat("admin.camps.is-town", "number" to id, "town" to it.name)) }
        if (!confirmed) return sender.sendMessage(Messages.chat("admin.camps.remove-ask", "number" to id))
        if (!camps.remove(id)) return
        world(camp)?.let { folk.sendAway(camp, it) }
        camps.log(sender.name, "removed camp $id at ${camp.x} ${camp.z}")
        plugin.logger.info("${sender.name} removed camp $id at ${camp.x} ${camp.z}")
        sender.sendMessage(Messages.chat("admin.camps.removed", "number" to id))
    }

    /** Place, distance (only in the same world) and whether it's found, one line each. */
    private fun details(player: Player, camp: Camp): List<Component> {
        val at = player.location
        return listOfNotNull(
            describe("admin.camps.menu-place", camp),
            if (camp.world != player.world.uid) null else Messages.text(
                "admin.camps.menu-distance",
                "blocks" to "%,d".format(Locale.ENGLISH, camp.distance(at.x, at.z).roundToInt()),
                "direction" to Messages.text(Direction.of(camp.x + 0.5 - at.x, camp.z + 0.5 - at.z).key),
            ),
            describe("admin.camps.menu-found", camp),
        )
    }

    private fun icon(camp: Camp) = if (camp.foundBy != null) Material.CAMPFIRE else Material.SOUL_CAMPFIRE

    fun menu(player: Player, page: Int = 0) {
        val at = player.location
        val all = plugin.server.worlds.flatMap { camps.inWorld(it.uid) }
            .sortedWith(compareBy({ it.world != player.world.uid }, { it.distance(at.x, at.z) }))
        val pages = ((all.size + Choices.MOST - 1) / Choices.MOST).coerceAtLeast(1)
        // Camps can be gone since the page before was opened.
        val shown = page.coerceIn(0, pages - 1)
        plugin.menus.open(player, Choices(
            title = Messages.text("admin.camps.menu-title"),
            text = listOf(Messages.text("admin.camps.menu-heading")) +
                if (all.isEmpty()) listOf(Messages.text("admin.camps.none"))
                else listOf(Messages.text("admin.camps.menu-count", "count" to all.size, "found" to all.count { it.foundBy != null }), Messages.text("admin.camps.menu-order")),
            icon = Material.CAMPFIRE,
            buttons = all.drop(shown * Choices.MOST).take(Choices.MOST).map { camp ->
                Button(describe("admin.camps.menu-camp", camp), icon(camp), describe("admin.camps.menu-camp-hint", camp), details(player, camp)) { one(player, camp.id, shown) }
            },
            tools = listOf(
                Button(Messages.text("admin.towns.menu-button"), Material.BELL, Messages.text("admin.towns.menu-button-hint", "count" to (plugin.townStaff?.count ?: 0))) { plugin.townStaff?.menu(player) },
                Button(Messages.text("admin.camps.find-button"), Material.SPYGLASS, Messages.text("admin.camps.find-hint")) { findNew(player) },
                Button(Messages.text("admin.camps.spawn-button"), Material.OAK_SAPLING, Messages.text("admin.camps.spawn-hint")) { spawn(player) },
            ),
            pages = Pages(shown, pages) { menu(player, it) },
        ))
    }

    private fun one(player: Player, id: Int, page: Int) {
        val camp = find(player, id) ?: return
        plugin.menus.open(player, Choices(
            title = describe("admin.camps.camp-title", camp),
            text = listOf(describe("admin.camps.camp-heading", camp)) + details(player, camp),
            icon = icon(camp),
            buttons = listOf(
                Button(Messages.text("admin.camps.go-button"), Material.ENDER_PEARL, Messages.text("admin.camps.go-hint")) { goTo(player, id) },
                Button(Messages.text("admin.camps.remove-button"), Material.BARRIER, Messages.text("admin.camps.remove-hint")) {
                    plugin.menus.open(player, Confirm(
                        title = describe("admin.camps.remove-title", camp),
                        text = listOf(describe("admin.camps.remove-title", camp), Messages.text("admin.camps.remove-text"), Messages.text("admin.camps.remove-text-2")),
                        yes = Messages.text("admin.camps.remove-yes"),
                        no = Messages.text("admin.camps.remove-no"),
                        onNo = { one(player, id, page) },
                        // The permission can be gone by now: forms stay open for a long time.
                        onYes = { if (player.hasPermission("femtowns.admin")) remove(player, id, confirmed = true) },
                    ))
                },
            ),
            onBack = { menu(player, page) },
        ))
    }

    private companion object {
        const val PAGE = 8
        /** Two camps never touch, and neither do the towns they grow into. */
        const val ROOM = 150.0
        const val MOST_STEEP = 3
        /** How far to look, in steps of the data pack's "spacing". */
        const val SEARCH = 12
        const val MOST_TRIES = 20
        /** The game tells the corner a camp starts from, which can be up to this far from its fire. */
        const val NEAR_START = 40.0
    }
}
