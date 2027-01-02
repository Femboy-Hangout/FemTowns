package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.economy.Money
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * What towns pay every week. The rules are in [Upkeep]; this looks at the clock, fills the purse and tells people. Filling it
 * goes like growing: what's paid is saved as [Town.filling] first, and after a crash it counts as paid.
 */
class TownUpkeep(private val plugin: FemTownsPlugin, private val towns: TownRegistry, private val money: Money) {
    /** Which day staff, or the console (null), last heard about a town. */
    private data class Told(val who: UUID?, val town: Int)
    private val lastTold = ConcurrentHashMap<Told, LocalDate>()

    fun price(town: Town): Int = plugin.settings.upkeep.of(town.stage)

    /** Also right in the first minute, when it isn't saved yet. */
    fun of(town: Town): Upkeep = town.upkeep ?: Upkeep.start(Instant.now())

    /** Whole days it goes on without putting anything in, and a part of one counts. */
    fun daysLeft(town: Town): Long = Claiming.daysLeft(Duration.between(Instant.now(), of(town).paidUntil(price(town).toLong())).toMillis().coerceAtLeast(0))

    /** Before anyone can fill a purse again. */
    fun recover() {
        for (town in towns.all().filter { it.filling > 0 }) towns.change(town.id, edit = ::filled).whenComplete { _, error ->
            if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't put ${town.filling} in the purse of ${town.name}. The next start tries again.", error)
            else plugin.logger.warning("The server stopped while someone put ${town.filling} in the purse of ${town.name}. It's in there now. If the money was never taken, it was free.")
        }
    }

    /** What's on its way is in, and a paused town goes on right away. */
    private fun filled(town: Town): Town? {
        if (town.filling == 0 || town.state != Town.State.ACTIVE) return null
        val before = of(town)
        return checked(town.copy(upkeep = before.copy(purse = before.purse + town.filling), filling = 0))
    }

    private fun checked(town: Town): Town {
        if (town.stage < 2) return town
        val now = Instant.now()
        val upkeep = of(town).check(now, price(town).toLong())
        val after = town.with(upkeep, now)
        return if (upkeep.paused) after else after.copy(weeksTold = -1, staffWait = 0)
    }

    /** Every minute. */
    fun check() {
        for (town in towns.all()) {
            if (checked(town) != town || town.upkeep == null && town.stage > 1) towns.change(town.id) { if (it.state == Town.State.ACTIVE) checked(it) else null }.whenComplete { now, error ->
                if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't save the upkeep of ${town.name}.", error)
                else if (now != null && now.isPaused && !town.isPaused) plugin.logger.info("${now.name} of ${now.founderName} is paused, because there's not enough in its purse")
            }
            warn(town)
            if (town.needsStaff(Instant.now())) alert(town)
        }
    }

    /** The founder hears it when it's paused and then once a week, or when they come back. */
    private fun warn(town: Town) {
        val weeks = town.upkeep?.takeIf { it.paused }?.unpaidWeeks(Instant.now()) ?: return
        if (weeks <= town.weeksTold) return
        val founder = plugin.server.getPlayer(town.founder) ?: return
        val price = plugin.money.format(price(town))
        founder.sendMessage(Messages.chat("upkeep.paused", "town" to town.name, "price" to price))
        founder.sendMessage(Messages.chat("upkeep.what-now"))
        if (weeks > 0) founder.sendMessage(Messages.chat(if (weeks < Upkeep.WEEKS_UNTIL_STAFF) "upkeep.staff-soon" else "upkeep.staff-now", "weeks" to weeks, "until" to Upkeep.WEEKS_UNTIL_STAFF))
        towns.change(town.id) { if (it.isPaused) it.copy(weeksTold = weeks) else null }
    }

    /** Once a day for the console and for everyone from the staff who's online, until someone decides. */
    private fun alert(town: Town) {
        val lines = plugin.townStaff?.alert(town) ?: return
        val today = LocalDate.now()
        for (player in plugin.server.onlinePlayers) player.scheduler.run(plugin, {
            if (player.hasPermission("femtowns.admin") && lastTold.put(Told(player.uniqueId, town.id), today) != today) lines.forEach(player::sendMessage)
        }, null)
        if (lastTold.put(Told(null, town.id), today) != today) lines.forEach(plugin.server.consoleSender::sendMessage)
    }

    private class NotPaid(val key: String) : RuntimeException(key)

    /** On the thread of a founder or helper. [then] runs there too, once it's in. */
    fun fill(player: Player, id: Int, amount: Int, then: () -> Unit) {
        towns.get(id)?.takeIf { it.isFounder(player.uniqueId) || it.isHelper(player.uniqueId) } ?: return player.sendMessage(Messages.chat("town.gone"))
        towns.change(id) { now ->
            if (now.state != Town.State.ACTIVE || now.filling > 0) throw NotPaid("upkeep.busy")
            if (amount < 1 || amount > of(now).room(price(now).toLong())) throw NotPaid("upkeep.full")
            now.copy(filling = amount)
        }.thenCompose {
            pauseForTest("purse-paying")
            plugin.onPlayer(player) { when (money.take(player.uniqueId, amount)) {
                Money.Paid.TOO_LITTLE -> throw NotPaid("upkeep.too-little")
                Money.Paid.NOT_WORKING -> throw NotPaid("grow.no-economy")
                Money.Paid.YES -> Unit
            } }.handle { _, error -> if (error == null) null else forget(id).handle<Unit> { _, _ -> throw error } }.thenCompose { it ?: CompletableFuture.completedFuture(Unit) }
        }.thenCompose {
            pauseForTest("purse-paid")
            towns.change(id) { failForTest("purse-paid"); filled(it) }.handle { now, error ->
                if (error == null && now != null) CompletableFuture.completedFuture(now)
                // Not saved, or the town was given up in between.
                else refundAfter(error ?: NotPaid("town.gone"), plugin.isEnabled, callOff = { towns.change(id) { failForTest("call-off"); it.copy(filling = 0) } }) {
                    if (!money.give(player.uniqueId, amount)) plugin.logger.severe("${player.name} (${player.uniqueId}) put $amount in the purse of town $id, which failed, and couldn't be refunded. Give it back by hand.")
                }
            }.thenCompose { it }
        }.whenComplete { town, error ->
            if (error == null) {
                player.sendMessage(Messages.chat("upkeep.filled", "price" to money.format(amount), "town" to town.name, "days" to daysLeft(town)))
                player.scheduler.run(plugin, { then() }, null)
                return@whenComplete
            }
            val cause = generateSequence(error) { it.cause }.last()
            if (error.isStillPaid) {
                plugin.logger.log(Level.SEVERE, "${player.name} put $amount in the purse of town $id, but it couldn't be saved. It's in there at the next start, so don't refund them.", error)
                if (plugin.isEnabled) player.sendMessage(Messages.chat("town.paid-later"))
                return@whenComplete
            }
            if (cause is LeftServer) return@whenComplete
            if (cause !is NotPaid) plugin.logger.log(Level.SEVERE, "Couldn't fill the purse of town $id.", error)
            player.sendMessage(Messages.chat((cause as? NotPaid)?.key ?: "town.failed"))
        }
    }

    private fun forget(id: Int) = towns.change(id) { it.copy(filling = 0) }

    /** Staff wait another four weeks before they hear about it again. */
    fun leaveAlone(id: Int, by: String): CompletableFuture<Town?> = towns.change(id, by to "leaves town $id alone for ${Upkeep.WEEKS_UNTIL_STAFF} more weeks") {
        if (it.needsStaff(Instant.now())) it.copy(staffWait = (Instant.now() + Upkeep.WEEK.multipliedBy(Upkeep.WEEKS_UNTIL_STAFF.toLong())).toEpochMilli()) else null
    }

    /** Only for tests: as if [days] went by for this town. */
    fun skip(id: Int, days: Int): CompletableFuture<Town?> = towns.change(id) { town ->
        val back = Duration.ofDays(days.toLong())
        // What staff heard today doesn't count anymore.
        lastTold.keys.removeIf { it.town == id }
        town.copy(upkeep = of(town).let { it.copy(due = it.due - back) }, staffWait = (town.staffWait - back.toMillis()).coerceAtLeast(0),
            workers = town.workers.mapValues { (_, worker) -> worker.copy(since = worker.since - back.toMillis(), changedAt = worker.changedAt?.let { it - back.toMillis() }) })
    }

    /** One line about how it's going. */
    fun state(town: Town): Component {
        val upkeep = of(town)
        return if (upkeep.paused) Messages.text("upkeep.state-paused", "weeks" to upkeep.unpaidWeeks(Instant.now())) else Messages.text("upkeep.state-paid", "days" to daysLeft(town))
    }
}
