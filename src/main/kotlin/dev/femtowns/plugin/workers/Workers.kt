package dev.femtowns.plugin.workers

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.towns.Claiming
import dev.femtowns.plugin.towns.LeftServer
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.towns.TownRegistry
import dev.femtowns.plugin.towns.onPlayer
import dev.femtowns.plugin.towns.pauseForTest
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/** Talking to a town's workers: what's in their storage, taking it, and what they work on. A slot is a place for one worker, from 1. */
class Workers(
    private val plugin: Plugin, private val towns: TownRegistry, private val parcels: Parcels, private val menus: Menus, private val rules: () -> WorkerRules,
    /** Their villager gets another look right away. */
    private val changed: (Town) -> Unit,
) {
    private fun say(player: Player, key: String, vararg values: Pair<String, Any>) = player.sendMessage(Messages.text(key, *values))

    private fun name(kind: Worker.Kind) = Messages.text(kind.label)

    private fun slots(town: Town) = 1..Worker.slots(town.stage)

    /** Null when they're told why not. Menus stay open for a long time, so this is asked every time. */
    private fun town(player: Player, id: Int, founder: Boolean = false): Town? {
        val town = towns.get(id)?.takeIf { it.isFounder(player.uniqueId) || !founder && it.isHelper(player.uniqueId) }
        if (town == null) player.sendMessage(Messages.chat("town.gone"))
        return town
    }

    /** Something would be lost if the town is given up now. */
    fun haveSomething(town: Town) = town.workers.values.any { it.settled(town.workingUntil(Instant.now()), rules()).total > 0 }

    /** What the button in `/town` says about them. */
    fun hint(town: Town): Component {
        val now = town.workingUntil(Instant.now())
        val working = slots(town).mapNotNull { town.workers[it]?.settled(now, rules()) }
        return if (working.size < slots(town).last) Messages.text("workers.hint-pick")
        else Messages.text("workers.stored", "count" to working.sumOf { it.total }, "most" to working.sumOf { rules().most(it.kind) })
    }

    /** From `/town`. With one worker there's nothing to choose. */
    fun all(player: Player, id: Int, back: () -> Unit) {
        val town = town(player, id) ?: return
        if (slots(town).last == 1) return one(player, id, 1, back)
        val now = town.workingUntil(Instant.now())
        menus.open(player, Choices(
            title = Messages.text("workers.title"),
            text = listOf(Messages.text("workers.heading")),
            icon = Material.CHEST,
            buttons = slots(town).map { slot ->
                val worker = town.workers[slot]?.settled(now, rules())
                Button(worker?.let { name(it.kind) } ?: Messages.text("workers.nobody"), worker?.kind?.tool ?: Material.PLAYER_HEAD,
                    if (worker == null) Messages.text("workers.hint-pick") else Messages.text("workers.stored", "count" to worker.total, "most" to rules().most(worker.kind))) {
                    one(player, id, slot) { all(player, id, back) }
                }
            },
            onBack = back,
        ))
    }

    /** Someone talked to the worker's villager. */
    fun talk(player: Player, town: Town, slot: Int) {
        val kind = town.workers[slot]?.kind
        if (!town.isFounder(player.uniqueId) && !town.isHelper(player.uniqueId)) {
            return say(player, "workers.visitor", "worker" to (kind?.let(::name) ?: Messages.text("workers.nobody")), "town" to town.name)
        }
        one(player, town.id, slot, null)
    }

    private fun one(player: Player, id: Int, slot: Int, back: (() -> Unit)?) {
        val town = town(player, id) ?: return
        if (slot !in slots(town)) return
        val founder = town.isFounder(player.uniqueId)
        val rules = rules()
        val worker = town.workers[slot]?.settled(town.workingUntil(Instant.now()), rules)
            ?: return if (founder) pick(player, id, slot, back) else say(player, "workers.no-job")
        val work = rules.of(worker.kind)
        val making = worker.making(rules)
        val again = { one(player, id, slot, back) }
        val state = when {
            town.isPaused -> Messages.text("workers.paused")
            worker.total >= rules.most(worker.kind) -> Messages.text("workers.full")
            else -> Messages.text("workers.full-in", "hours" to (worker.untilFull(rules) + TimeUnit.HOURS.toMillis(1) - 1) / TimeUnit.HOURS.toMillis(1))
        }
        menus.open(player, Choices(
            title = name(worker.kind),
            text = listOf(
                Messages.text("workers.makes", "count" to work.perDay, "item" to item(making)),
                Messages.text("workers.in-storage", "count" to worker.total, "most" to rules.most(worker.kind)),
                state,
            ),
            icon = worker.kind.tool,
            buttons = listOf(
                if (worker.total == 0) Button(Messages.text("workers.empty-button"), Material.BARREL, action = again)
                else Button(Messages.text("workers.take-button"), Material.CHEST, list(worker.stored)) { take(player, id, slot) },
            ) + (if (!founder || work.makes.size < 2) emptyList() else work.makes.map { item ->
                Button(Messages.text("workers.make-button", "item" to item(item)), Material.matchMaterial(item) ?: Material.BARREL,
                    Messages.text(if (item == making) "workers.make-now" else "workers.make-hint")) { make(player, id, slot, item, again) }
            }) + listOfNotNull(
                if (!founder) null else Button(Messages.text("workers.change-button"), Material.PLAYER_HEAD, Messages.text("workers.change-hint", "days" to rules.daysBetweenChanges)) {
                    val now = town(player, id, founder = true) ?: return@Button
                    val problem = now.workers[slot]?.let { cantChange(it, now) }
                    if (problem != null) player.sendMessage(problem) else pick(player, id, slot, again)
                },
            ),
            onBack = back,
        ))
    }

    /** Why this worker can't be swapped for another one right now. */
    private fun cantChange(worker: Worker, town: Town): Component? {
        val now = Instant.now()
        val left = worker.changedAt?.let { it + TimeUnit.DAYS.toMillis(rules().daysBetweenChanges.toLong()) - now.toEpochMilli() } ?: 0
        return when {
            left > 0 -> Messages.text("workers.wait", "days" to Claiming.daysLeft(left))
            worker.settled(town.workingUntil(now), rules()).total > 0 -> Messages.text("workers.empty-first")
            else -> null
        }
    }

    private fun pick(player: Player, id: Int, slot: Int, back: (() -> Unit)?) {
        val town = town(player, id, founder = true) ?: return
        val rules = rules()
        menus.open(player, Choices(
            title = Messages.text("workers.pick-title"),
            text = listOf(Messages.text("workers.pick-text"), Messages.text("workers.pick-text-2")),
            icon = Material.PLAYER_HEAD,
            buttons = Worker.Kind.entries.filter { kind -> town.workers.values.none { it.kind == kind } }.map { kind ->
                val work = rules.of(kind)
                val items = Component.join(JoinConfiguration.separators(Component.text(", "), Messages.text("workers.or")), work.makes.map(::item))
                Button(name(kind), kind.tool, Messages.text("workers.a-day", "count" to work.perDay, "items" to items)) {
                    menus.open(player, Confirm(
                        title = name(kind),
                        text = listOf(
                            Messages.text("workers.sure", "worker" to name(kind)),
                            Messages.text("workers.a-day", "count" to work.perDay, "items" to items),
                            Messages.text("workers.sure-storage", "days" to rules.days),
                            Messages.text("workers.sure-change", "days" to rules.daysBetweenChanges),
                        ),
                        yes = Messages.text("workers.sure-yes"), no = Messages.text("menu.back"),
                        onNo = { pick(player, id, slot, back) }, onYes = { takeOn(player, id, slot, kind) },
                    ))
                }
            },
            onBack = back,
        ))
    }

    private class NotNow(val text: Component) : RuntimeException("Not now")

    private fun failed(player: Player, what: String, error: Throwable) {
        val cause = generateSequence(error) { it.cause }.last()
        if (cause is LeftServer) return
        if (cause !is NotNow) plugin.logger.log(Level.SEVERE, "Couldn't $what for ${player.name}.", error)
        player.sendMessage((cause as? NotNow)?.text ?: Messages.chat("town.failed"))
    }

    private fun takeOn(player: Player, id: Int, slot: Int, kind: Worker.Kind) {
        towns.change(id) { town ->
            if (town.state != Town.State.ACTIVE || !town.isFounder(player.uniqueId) || slot !in slots(town)) throw NotNow(Messages.chat("town.gone"))
            val old = town.workers[slot]
            if (town.workers.values.any { it.kind == kind }) throw NotNow(Messages.text("workers.have-one", "worker" to name(kind)))
            old?.let { cantChange(it, town) }?.let { throw NotNow(it) }
            val now = Instant.now()
            town.copy(workers = town.workers + (slot to Worker(kind, rules().of(kind).makes.first(), since = town.workingUntil(now), changedAt = if (old == null) null else now.toEpochMilli())))
        }.whenComplete { town, error ->
            if (error != null) return@whenComplete failed(player, "take on a worker", error)
            if (town == null) return@whenComplete player.sendMessage(Messages.chat("town.gone"))
            changed(town)
            plugin.logger.info("${town.name} of ${town.founderName} has a ${kind.id} now")
            say(player, "workers.started", "worker" to name(kind), "item" to item(rules().of(kind).makes.first()))
        }
    }

    private fun make(player: Player, id: Int, slot: Int, item: String, then: () -> Unit) {
        val before = town(player, id, founder = true)?.workers?.get(slot) ?: return
        if (before.making(rules()) == item) return then()
        towns.change(id) { town ->
            val worker = town.workers[slot]?.takeIf { town.isFounder(player.uniqueId) && it.kind == before.kind && item in rules().of(it.kind).makes }
            // What's done already stays what it was.
            worker?.settled(town.workingUntil(Instant.now()), rules())?.let { town.copy(workers = town.workers + (slot to it.copy(makes = item))) }
        }.whenComplete { town, error ->
            if (error != null) return@whenComplete failed(player, "change what a worker makes", error)
            if (town == null) return@whenComplete
            say(player, "workers.makes-now", "worker" to name(before.kind), "item" to item(item))
            player.scheduler.run(plugin, { then() }, null)
        }
    }

    /** Everything they can carry. */
    private fun take(player: Player, id: Int, slot: Int) {
        val here = player.location
        val town = town(player, id) ?: return
        // From anywhere would be a chest in your pocket.
        if (towns.at(here.world.uid, here.blockX, here.blockZ)?.id != id) return say(player, "workers.too-far", "town" to town.name)
        val rules = rules()
        val items = player.inventory.storageContents
        val empty = items.count { it == null || it.isEmpty }
        val beside = HashMap<String, Int>()
        for (item in items) if (item != null && !item.isEmpty && item.amount < item.maxStackSize && item.isSimilar(ItemStack(item.type))) beside.merge("${item.type.key}", item.maxStackSize - item.amount, Int::plus)

        var parcel: Parcels.Parcel? = null
        var left = 0
        towns.change(id, also = { db -> parcel?.let { parcels.write(db, it) } }) { now ->
            if (now.state != Town.State.ACTIVE || !now.isFounder(player.uniqueId) && !now.isHelper(player.uniqueId)) throw NotNow(Messages.chat("town.gone"))
            val worker = now.workers[slot]?.settled(now.workingUntil(Instant.now()), rules) ?: return@change null
            val some = Worker.fitting(worker.stored, empty, beside) { Material.matchMaterial(it)?.maxStackSize ?: 0 }
            left = worker.total - some.values.sum()
            if (some.isEmpty()) throw NotNow(Messages.text(if (left == 0) "workers.nothing" else "workers.no-room", "worker" to name(worker.kind)))
            parcel = Parcels.Parcel(player.uniqueId, worker.kind, some)
            now.copy(workers = now.workers + (slot to worker.without(some)))
        }.thenCompose { taken ->
            val mine = parcel
            if (taken == null || mine == null) throw NotNow(Messages.chat("town.gone"))
            pauseForTest("work-taken")
            plugin.onPlayer(player) { parcels.hand(player, mine) }.whenComplete { _, error ->
                if (error == null) return@whenComplete
                // Not theirs yet, but it's written down that they get it.
                parcels.keep(mine)
            }.thenApply { mine }
        }.whenComplete { mine, error ->
            if (error != null) return@whenComplete failed(player, "take from a worker", error)
            say(player, "workers.taken", "worker" to name(mine.kind), "items" to list(mine.items))
            if (left > 0) say(player, "workers.rest", "count" to left)
        }
    }

    companion object {
        private fun item(name: String): Component = Material.matchMaterial(name)?.let { ItemStack(it).effectiveName() } ?: Component.text(name)

        /** `16 x Oak Log, 3 x Birch Log`. */
        fun list(items: Map<String, Int>): Component = Component.join(JoinConfiguration.commas(true), items.map { (name, count) -> Messages.text("workers.count", "count" to count, "item" to item(name)) })
    }
}
