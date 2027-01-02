package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.camps.Camp
import dev.femtowns.plugin.camps.CampFolk
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.lands.ChunkPos
import dev.femtowns.plugin.lands.LandsRefused
import dev.femtowns.plugin.lands.LandsTowns
import me.angeschossen.lands.api.applicationframework.util.ULID
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Statistic
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * Buying a camp, and giving a town up. The server can stop at any moment, so every step is saved before the next one:
 *
 * 1. CLAIMING is saved, then the land is made. Nothing is paid yet.
 * 2. PAYING is saved, then the money and the bread are taken.
 * 3. ACTIVE is saved. Only now it's a town.
 *
 * [recover] ends what was left halfway, see [Town.State]. FemEconomy can't say if a payment went through, so from PAYING
 * on the town is always finished. Bread is never given back after a crash: the player's inventory went back in time too.
 */
class Claiming(
    private val plugin: FemTownsPlugin,
    private val towns: TownRegistry,
    private val camps: CampRegistry,
    private val folk: CampFolk,
    private val lands: LandsTowns,
    private val money: Money,
) {
    /** Camps whose land we're claiming right now, so [dev.femtowns.plugin.lands.CampClaims] lets us. */
    private val working: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** Towns whose land couldn't be made again. */
    private val hopeless: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    fun tryAgain(town: Town) { hopeless -= town.id }

    fun isWorkingOn(camp: Int) = camp in working

    /** What a player needs, and has. [hours] is null when they don't have to wait. */
    class Needs(val money: Int, val balance: Long, val bread: Int, val hasBread: Int, val hours: Int?, val hasHours: Int) {
        val enough get() = balance >= money && hasBread >= bread && hours == null
    }

    /** The first reason why this camp can't be bought by [player] at all, as a text, or null. Money, bread and hours are in [needs]. */
    fun problem(player: Player, camp: Camp): net.kyori.adventure.text.Component? {
        val settings = plugin.settings.towns
        val world = plugin.server.getWorld(camp.world)
        val waitUntil = towns.leftAt(player.uniqueId)?.takeUnless { towns.isAllowed(player.uniqueId) }?.plus(TimeUnit.DAYS.toMillis(settings.daysUntilNextClaim.toLong()))
        val now = System.currentTimeMillis()
        return when {
            world == null || camps.get(camp.id)?.removed != false || towns.atCamp(camp.id) != null -> Messages.text("claim.taken")
            plugin.clearing?.of(camp.id) != null -> Messages.text("claim.clearing", "days" to daysLeft((plugin.clearing!!.of(camp.id)!!.at - now).coerceAtLeast(1)))
            money.name == null -> Messages.text("claim.no-economy")
            towns.foundedBy(player.uniqueId).size >= settings.perPlayer -> Messages.text("claim.has-town")
            towns.all().size >= settings.mostOnServer -> Messages.text("claim.server-full", "most" to settings.mostOnServer)
            settings.newPerDay > 0 && towns.boughtSince(today()) >= settings.newPerDay -> enoughToday()
            waitUntil != null && now < waitUntil -> Messages.text("claim.wait", "days" to daysLeft(waitUntil - now))
            lands.inTheWay(world, ChunkPos(camp.x shr 4, camp.z shr 4)) != null -> Messages.text("claim.no-room")
            else -> null
        }
    }

    /** When today began, by the server's clock. */
    private fun today() = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** In hours, because midnight on the server isn't midnight for everyone. */
    private fun enoughToday(): net.kyori.adventure.text.Component {
        val tomorrow = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val hour = TimeUnit.HOURS.toMillis(1)
        return Messages.text("claim.enough-today", "most" to plugin.settings.towns.newPerDay, "hours" to (tomorrow - System.currentTimeMillis() + hour - 1).coerceAtLeast(1) / hour)
    }

    /** Just the camp, or what's built around it too. */
    fun price(camp: Int): dev.femtowns.plugin.Settings.Claim = plugin.settings.claim.let { plugin.builds?.of(camp)?.claimPrice(it) ?: it }

    fun needs(player: Player, camp: Camp): Needs {
        val price = price(camp.id)
        val hours = hours(player)
        val least = plugin.settings.towns.playtimeHours
        return Needs(price.money, money.balance(player.uniqueId) ?: 0, price.bread, player.inventory.storageContents.filter(::isBread).sumOf { it!!.amount },
            least.takeIf { hours < it && !towns.isAllowed(player.uniqueId) }, hours)
    }

    private fun hours(player: Player) = player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20 / 3600

    /** Bread with a name or a custom item made of bread isn't bread. */
    private fun isBread(item: ItemStack?) = item != null && item.type == Material.BREAD && !item.hasItemMeta()

    /** On the player's thread, after they said yes to [price]. Everything is checked again, because the question can have been open for long. */
    fun buy(player: Player, camp: Camp, name: String, price: dev.femtowns.plugin.Settings.Claim) {
        val settings = plugin.settings
        if (price(camp.id) != price) return say(player, "claim.price-changed")
        problem(player, camp)?.let { return player.sendMessage(Messages.chat("claim.cant", "why" to it)) }
        if (!needs(player, camp).enough) return say(player, "claim.not-enough")
        if (TownNames.problem(name, settings.towns.badWords) != null) return say(player, "town.name.refused")
        val world = plugin.server.getWorld(camp.world) ?: return
        val y = camp.y ?: return say(player, "claim.failed")
        val landName = lands.freeName(player.name) ?: return say(player, "claim.failed")
        val (town, refused) = towns.reserve(settings.towns.mostOnServer, settings.towns.newPerDay, today(), settings.towns.perPlayer, camp.id, camp.world, camp.x, camp.z, player.uniqueId, player.name, name, landName, plugin.builds?.of(camp.id)?.stage ?: 1)
        if (town == null) return when (refused) {
            TownRegistry.Refused.NAME_TAKEN -> say(player, "town.name.taken")
            TownRegistry.Refused.HAS_TOWN -> player.sendMessage(Messages.chat("claim.cant", "why" to Messages.text("claim.has-town")))
            TownRegistry.Refused.FULL -> player.sendMessage(Messages.chat("claim.cant", "why" to Messages.text("claim.server-full", "most" to settings.towns.mostOnServer)))
            TownRegistry.Refused.TODAY -> player.sendMessage(Messages.chat("claim.cant", "why" to enoughToday()))
            else -> say(player, "claim.taken-now")
        }
        say(player, "claim.busy")
        working += camp.id
        towns.begin(town)
            .thenCompose { pauseForTest("claiming"); plugin.onPlayer(player) { lands.create(player, Location(world, camp.x + 0.5, y.toDouble(), camp.z + 0.5), name, landName) } }
            .thenCompose { it }
            .thenCompose { land -> pauseForTest("land"); towns.change(town.id) { it.copy(land = land.toString(), state = Town.State.PAYING) } }
            .thenCompose { pauseForTest("paying"); plugin.onPlayer(player) { pay(player, camp, price) } }
            .thenCompose { stats ->
                pauseForTest("paid")
                towns.change(town.id) { failForTest("paid"); it.copy(state = Town.State.ACTIVE, paid = price.money) }.handle { bought, error ->
                    if (error == null && bought != null) CompletableFuture.completedFuture(stats)
                    else refundAfter(error ?: IllegalStateException("The town is gone"), plugin.isEnabled,
                        callOff = { towns.change(town.id) { failForTest("call-off"); it.copy(state = Town.State.LEAVING) } }, refund = { giveBack(player, price) })
                }.thenCompose { it }
            }
            .whenComplete { stats, error ->
                if (error == null) {
                    working -= camp.id
                    done(player, towns.get(town.id) ?: return@whenComplete, stats, price.money)
                } else if (error.isStillPaid) {
                    working -= camp.id
                    plugin.logger.log(Level.SEVERE, "${player.name} paid for the town ${town.name}, but it couldn't be saved. They get it at the next start, so don't refund them.", error)
                    if (plugin.isEnabled) player.sendMessage(Messages.chat("town.paid-later"))
                } else if (plugin.isEnabled) undo(town, error) { reason -> player.scheduler.run(plugin, { player.sendMessage(Messages.chat(reason)) }, null) }
            }
    }

    /** Something the player has to hear. [key] is a text. */
    private class NotPaid(val key: String) : RuntimeException(key)

    private class Stats(val hours: Int, val balance: Long)

    /** All in one tick on the player's thread, so nothing can be spent or dropped in between. */
    private fun pay(player: Player, camp: Camp, price: dev.femtowns.plugin.Settings.Claim): Stats {
        val had = needs(player, camp)
        if (!had.enough) throw NotPaid("claim.not-enough")
        var left = price.bread
        val items = player.inventory.storageContents
        for (i in items.indices) {
            val item = items[i]
            if (left == 0 || !isBread(item)) continue
            val taken = minOf(left, item!!.amount)
            left -= taken
            items[i] = if (taken == item.amount) null else item.clone().also { it.amount -= taken }
        }
        // Last, so nothing can go wrong anymore once it's paid.
        if (price.money > 0) when (money.take(player.uniqueId, price.money)) {
            Money.Paid.TOO_LITTLE -> throw NotPaid("claim.not-enough")
            Money.Paid.NOT_WORKING -> throw NotPaid("claim.failed")
            Money.Paid.YES -> Unit
        }
        player.inventory.storageContents = items
        return Stats(had.hasHours, had.balance)
    }

    private fun giveBack(player: Player, price: dev.femtowns.plugin.Settings.Claim) {
        if (price.money > 0 && !money.give(player.uniqueId, price.money)) {
            plugin.logger.severe("${player.name} (${player.uniqueId}) paid ${price.money} for a town they didn't get, and couldn't be refunded. Give it back by hand.")
        }
        if (price.bread > 0) player.scheduler.run(plugin, {
            player.inventory.addItem(ItemStack(Material.BREAD, price.bread)).values.forEach { player.world.dropItem(player.location, it) }
        }, null)
    }

    private fun done(player: Player, town: Town, stats: Stats, price: Int) {
        towns.usedAllowance(player.uniqueId)
        towns.saveStats("claim", stats.hours, stats.balance, price)
        plugin.logger.info("${player.name} founded the town ${town.name} at ${town.x} ${town.z}")
        plugin.townAccess?.giveSoon(player)
        plugin.upgrades?.markYards(town)
        camps.get(town.camp)?.let { camp -> plugin.server.getWorld(camp.world)?.let { folk.visitNow(camp, it) } }
        player.scheduler.run(plugin, { for (key in listOf("claim.done", "claim.next-1", "claim.next-grow")) player.sendMessage(Messages.chat(key, "town" to town.name)) }, null)
    }

    /** Nothing is paid, or it's given back. The land goes first, so a crash in here is tried again at the next start. */
    private fun undo(town: Town, error: Throwable, tell: (String) -> Unit) {
        val cause = generateSequence(error) { it.cause }.last()
        if (cause !is NotPaid && cause !is LeftServer) plugin.logger.log(Level.WARNING, "Couldn't make the town ${town.name} for ${town.founderName}. Nothing was paid, or it was given back.", cause)
        towns.change(town.id) { it.copy(state = Town.State.LEAVING) }.thenCompose { end(town) }.whenComplete { _, failed ->
            working -= town.camp
            if (failed != null) plugin.logger.log(Level.SEVERE, "Couldn't clean up the town ${town.name}. The next start tries again.", failed)
            tell((cause as? NotPaid)?.key ?: "claim.failed")
        }
    }

    /** Deletes what there is of its land, and then the town. The camp is a camp again. */
    private fun end(town: Town): CompletableFuture<Town?> {
        val known = (towns.atCamp(town.camp)?.takeIf { it.id == town.id }?.land ?: town.land)?.let { ULID.fromString(it) }?.takeIf(lands::exists)
        val gone = if (known != null) lands.delete(known, town.founder) else lands.deleteLeftover(town.landName, town.founder)
        return gone.thenCompose { done ->
            if (known != null && done != true && lands.exists(known)) throw LandsRefused("Lands didn't delete ${town.landName}")
            pauseForTest("deleted")
            towns.change(town.id) { it.copy(state = Town.State.GONE) }
        }
    }

    /** Gives a town up. [by] is who did it, for the log. The answer is false when it was gone already. */
    fun abandon(town: Town, by: String): CompletableFuture<Boolean> =
        towns.change(town.id, by to "ended the town ${town.name} of ${town.founderName} at ${town.x} ${town.z}") {
            if (it.state == Town.State.ACTIVE) it.copy(state = Town.State.LEAVING) else null
        }.thenCompose { leaving ->
            if (leaving == null) return@thenCompose CompletableFuture.completedFuture(false)
            pauseForTest("leaving")
            end(leaving).thenApply {
                plugin.logger.info("$by ended the town ${town.name} of ${town.founderName} at ${town.x} ${town.z}")
                camps.get(town.camp)?.let { camp -> plugin.server.getWorld(camp.world)?.let { folk.visitNow(camp, it) } }
                true
            }
        }

    /** What was left halfway when the server stopped. Once Lands has loaded its lands. */
    fun recover() {
        for (town in towns.unfinished()) when (town.state) {
            Town.State.PAYING -> towns.change(town.id) { it.copy(state = Town.State.ACTIVE, paid = price(town.camp).money) }.whenComplete { _, error ->
                if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't finish the town ${town.name}. The next start tries again.", error)
                else {
                    plugin.server.getPlayer(town.founder)?.let { plugin.townAccess?.giveSoon(it) }
                    plugin.logger.warning("The server stopped while ${town.founderName} was paying for ${town.name}. They have the town now. If the money was never taken, it was free.")
                }
            }
            else -> {
                val undo = if (town.state == Town.State.LEAVING) CompletableFuture.completedFuture<Town?>(town) else towns.change(town.id) { it.copy(state = Town.State.LEAVING) }
                undo.thenCompose { end(town) }.whenComplete { _, error ->
                    if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't clean up the town ${town.name}. The next start tries again.", error)
                    else plugin.logger.info("The server stopped while the town ${town.name} was being made or removed. That's cleaned up now.")
                }
            }
        }
    }

    /**
     * A town without its land: the server stopped before Lands saved it, or someone deleted it there. It's made again when
     * the founder is online, because Lands needs them for it.
     */
    fun remakeLand(town: Town, founder: Player): CompletableFuture<Boolean> {
        val world = plugin.server.getWorld(town.world) ?: return CompletableFuture.completedFuture(false)
        val y = camps.get(town.camp)?.y ?: return CompletableFuture.completedFuture(false)
        // It failed before, so it would fail again. Until staff repair the town.
        if (town.id in hopeless || !working.add(town.camp)) return CompletableFuture.completedFuture(false)
        return world.getChunkAtAsync(town.x shr 4, town.z shr 4)
            .thenCompose { lands.deleteLeftover(town.landName, town.founder) }
            .thenCompose { plugin.onPlayer(founder) {
                val name = lands.freeName(founder.name) ?: throw LandsRefused("no free land name for ${founder.name}")
                lands.create(founder, Location(world, town.x + 0.5, y.toDouble(), town.z + 0.5), town.name, name).thenApply { it to name }
            } }
            .thenCompose { it }
            .thenCompose { (land, name) -> towns.change(town.id) { it.copy(land = land.toString(), landName = name) } }
            .handle { changed, error ->
                working -= town.camp
                if (error != null) {
                    if (generateSequence(error) { it.cause }.last() !is LeftServer) hopeless += town.id
                    plugin.logger.log(Level.SEVERE, "The town ${town.name} has no land in Lands, and it couldn't be made again. Only the camp itself is protected.", error)
                }
                else plugin.logger.warning("The land of the town ${town.name} was gone, so it's made again.")
                changed != null
            }
    }

    private fun say(player: Player, key: String) = player.sendMessage(Messages.chat(key))

    companion object {
        fun daysLeft(millis: Long): Long = (millis + TimeUnit.DAYS.toMillis(1) - 1) / TimeUnit.DAYS.toMillis(1)
    }
}
