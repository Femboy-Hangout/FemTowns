package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Build
import dev.femtowns.plugin.buildings.BuildRegistry
import dev.femtowns.plugin.buildings.Construction
import dev.femtowns.plugin.buildings.HandIn
import dev.femtowns.plugin.buildings.Plot
import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.camps.Camp
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.storage.saveNow
import org.bukkit.Location
import net.kyori.adventure.text.Component
import org.bukkit.Statistic
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * Growing a town: handing in materials, paying, and building. Like with buying a camp every step is saved before the next
 * one, see [Town.Growing.Step]. The buildings' heights are saved before anything is paid.
 */
class Upgrades(
    private val plugin: FemTownsPlugin,
    private val towns: TownRegistry,
    private val camps: CampRegistry,
    private val builds: BuildRegistry,
    private val construction: Construction,
    private val money: Money,
) {
    /** Towns that are getting ready to pay, so a second click does nothing. */
    private val starting: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val building: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val marking: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    fun canGrow(town: Town) = town.stage < HIGHEST

    /** For the stage after this one. */
    fun materials(town: Town) = HandIn(cost(town).materials, town.given)

    fun cost(town: Town) = plugin.settings.growing(town.stage + 1)

    // Materials.

    private fun fits(material: String, item: ItemStack?) = Needed.of(material).fits(item)

    fun carries(player: Player, material: String): Int = player.inventory.storageContents.filter { fits(material, it) }.sumOf { it!!.amount }

    /**
     * On the player's thread. Takes what's still missing right away and gives back what turned out to be too much, because a
     * helper can hand in at the same moment. [stage] is the one the menu was about. The answer is the town as it will be, to show already.
     */
    fun handIn(player: Player, id: Int, stage: Int, material: String): Town? {
        val town = towns.get(id) ?: return null
        if (!canGrow(town) || town.growing != null || town.stage + 1 != stage || id in starting) return town
        val amount = materials(town).takes(material, carries(player, material))
        if (amount == 0) return town
        val taken = take(player, material, amount)
        var kept = 0
        towns.change(id) { now ->
            kept = if (canGrow(now) && now.growing == null && now.stage + 1 == stage) materials(now).takes(material, amount) else 0
            if (kept == 0) null else now.copy(given = materials(now).with(material, kept).given)
        }.whenComplete { _, error ->
            if (error != null) {
                kept = 0
                plugin.logger.log(Level.SEVERE, "Couldn't save what ${player.name} handed in, so they get it back.", error)
            }
            if (kept < amount) giveBack(player, taken, amount - kept)
            // Or after a crash the town has it and they do too. If they left, it's saved already.
            if (kept > 0) plugin.onPlayer(player) { player.saveNow(plugin.logger) }
        }
        return town.copy(given = materials(town).with(material, amount).given)
    }

    private fun take(player: Player, material: String, amount: Int): List<ItemStack> {
        var left = amount
        val taken = ArrayList<ItemStack>()
        val items = player.inventory.storageContents
        for (i in items.indices) {
            val item = items[i]
            if (left == 0 || !fits(material, item)) continue
            val some = minOf(left, item!!.amount)
            left -= some
            taken += item.clone().also { it.amount = some }
            items[i] = if (some == item.amount) null else item.clone().also { it.amount -= some }
        }
        player.inventory.storageContents = items
        return taken
    }

    private fun giveBack(player: Player, taken: List<ItemStack>, amount: Int) {
        plugin.onPlayer(player) {
            var left = amount
            for (item in taken.asReversed()) {
                if (left == 0) break
                val some = minOf(left, item.amount)
                left -= some
                player.inventory.addItem(item.clone().also { it.amount = some }).values.forEach { player.world.dropItem(player.location, it) }
            }
            player.sendMessage(Messages.chat("grow.gave-back", "count" to amount))
        }.whenComplete { _, error -> if (error != null) plugin.logger.warning("${player.name} (${player.uniqueId}) left before getting back $amount ${taken.first().type.key.key}. Give it back by hand.") }
    }

    // Paying.

    private class NotPaid(val text: Component) : RuntimeException("Not paid")

    /** On the founder's thread, after they said yes to [price]. */
    fun pay(player: Player, id: Int, stage: Int, price: Int) {
        val town = towns.get(id)?.takeIf { it.isFounder(player.uniqueId) } ?: return say(player, "town.gone")
        // A question about the stage before this one can still be open.
        if (!canGrow(town) || town.growing != null || town.stage + 1 != stage) return say(player, "grow.busy-already")
        if (town.isPaused) return say(player, "upkeep.no-growing")
        if (cost(town).money != price) return say(player, "claim.price-changed")
        if (!materials(town).isComplete) return say(player, "grow.not-complete")
        if ((money.balance(player.uniqueId) ?: return say(player, "grow.no-economy")) < price) return say(player, "grow.too-little")
        val camp = camps.get(town.camp) ?: return say(player, "town.failed")
        val world = plugin.server.getWorld(camp.world) ?: return say(player, "town.failed")
        val y = camp.y ?: return say(player, "town.failed")
        if (!starting.add(id)) return say(player, "grow.busy-already")
        say(player, "grow.busy")
        val hours = player.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20 / 3600
        val balance = money.balance(player.uniqueId) ?: 0
        construction.fullChest(world, camp, y, stage, builds.of(camp.id), builds)
            .thenCompose { chest ->
                if (chest != null) throw NotPaid(Messages.chat("grow.chest", "x" to chest.blockX, "y" to chest.blockY, "z" to chest.blockZ))
                construction.prepare(world, camp, y, stage, builds.of(camp.id))
            }
            .thenCompose { ready -> builds.change(camp.id) { it.copy(land = ready.land, levels = ready.levels) } }
            .thenCompose { towns.change(id) { now ->
                if (now.stage != town.stage || now.growing != null || !now.isFounder(player.uniqueId) || !materials(now).isComplete) null
                else now.copy(growing = Town.Growing(Town.Growing.Step.PAYING, stage, price))
            } }
            .thenCompose { now ->
                if (now == null) throw NotPaid(Messages.chat("grow.busy-already"))
                pauseForTest("grow-paying")
                plugin.onPlayer(player) { if (price > 0) when (money.take(player.uniqueId, price)) {
                    Money.Paid.TOO_LITTLE -> throw NotPaid(Messages.chat("grow.too-little"))
                    Money.Paid.NOT_WORKING -> throw NotPaid(Messages.chat("grow.no-economy"))
                    Money.Paid.YES -> Unit
                } }.handle { _, error -> if (error == null) null else forget(id, error) }.thenCompose { it ?: CompletableFuture.completedFuture(null) }
            }
            .thenCompose {
                pauseForTest("grow-paid")
                towns.change(id) { failForTest("grow-paid"); paid(it) }.handle { grown, error ->
                    if (error == null && grown != null) CompletableFuture.completedFuture(grown)
                    else refundAfter(error ?: IllegalStateException("The town is gone"), plugin.isEnabled, callOff = { towns.change(id) { failForTest("call-off"); it.copy(growing = null) } }) {
                        if (price > 0 && !money.give(player.uniqueId, price)) plugin.logger.severe("${player.name} (${player.uniqueId}) paid $price to grow ${town.name}, which failed, and couldn't be refunded. Give it back by hand.")
                    }
                }.thenCompose { it }
            }
            .whenComplete { grown, error ->
                starting -= id
                if (error == null) {
                    towns.saveStats("stage-$stage", hours, balance, price, TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - town.claimedAt).toInt())
                    return@whenComplete start(grown)
                }
                val cause = generateSequence(error) { it.cause }.last()
                if (error.isStillPaid) {
                    plugin.logger.log(Level.SEVERE, "${player.name} paid to grow ${town.name}, but it couldn't be saved. It grows at the next start, so don't refund them.", error)
                    if (plugin.isEnabled) player.sendMessage(Messages.chat("town.paid-later"))
                    return@whenComplete
                }
                if (cause is LeftServer) return@whenComplete
                if (cause !is NotPaid) plugin.logger.log(Level.SEVERE, "Couldn't grow the town ${town.name}.", error)
                player.sendMessage((cause as? NotPaid)?.text ?: Messages.chat("town.failed"))
            }
    }

    /** Staff move a town up without anyone paying. It never goes down: buildings can't be taken away. The answer is null when it worked, otherwise why not. */
    fun setStage(id: Int, stage: Int, by: String): CompletableFuture<Component?> {
        fun no(key: String) = CompletableFuture.completedFuture<Component?>(Messages.chat(key))
        val town = towns.get(id) ?: return no("town.gone")
        if (stage !in town.stage + 1..HIGHEST) return no("admin.towns.stage-only-up")
        val camp = camps.get(town.camp) ?: return no("town.failed")
        val world = plugin.server.getWorld(camp.world) ?: return no("town.failed")
        val y = camp.y ?: return no("town.failed")
        // It would start a new week for free.
        if (town.isPaused) return no("upkeep.no-growing")
        if (town.growing != null || id in building || !starting.add(id)) return no("grow.busy-already")
        // Counts as paid, or whoever buys the town after this founder would get it for the price of a camp.
        val worth = (town.stage + 1..stage).sumOf { plugin.settings.growing(it).money }
        return construction.fullChest(world, camp, y, stage, builds.of(camp.id), builds)
            .thenCompose { chest ->
                if (chest != null) throw NotPaid(Messages.chat("grow.chest", "x" to chest.blockX, "y" to chest.blockY, "z" to chest.blockZ))
                construction.prepare(world, camp, y, stage, builds.of(camp.id))
            }
            .thenCompose { ready -> builds.change(camp.id) { it.copy(land = ready.land, levels = ready.levels) } }
            .thenCompose { towns.change(id, log = by to "moved ${town.name} from stage ${town.stage} to $stage") { now ->
                if (now.stage != town.stage || now.growing != null) null else paid(now.copy(growing = Town.Growing(Town.Growing.Step.PAYING, stage, worth)))
            } }
            .handle { grown, error ->
                starting -= id
                if (error == null && grown != null) return@handle null.also { start(grown) }
                val cause = generateSequence(error) { it.cause }.lastOrNull()
                if (cause != null && cause !is NotPaid) plugin.logger.log(Level.SEVERE, "Couldn't move ${town.name} to stage $stage.", error)
                (cause as? NotPaid)?.text ?: Messages.chat(if (error == null) "grow.busy-already" else "town.failed")
            }
    }

    /** Nothing was taken, so it's a normal town again before anyone hears about it. */
    private fun forget(id: Int, error: Throwable): CompletableFuture<Unit?> =
        towns.change(id) { it.copy(growing = null) }.handle { _, _ -> throw error }

    private fun paid(town: Town): Town? {
        val growing = town.growing?.takeIf { it.state == Town.Growing.Step.PAYING } ?: return null
        val now = Instant.now()
        return town.with(town.upkeep?.startAgain(now) ?: Upkeep.start(now), now).copy(
            stage = growing.stage, paid = town.paid + growing.price, given = emptyMap(), growing = growing.copy(state = Town.Growing.Step.BUILDING), weeksTold = -1, staffWait = 0,
        )
    }

    /** It's paid: the yard opens and the building begins. */
    private fun start(town: Town) {
        plugin.logger.info("${town.name} of ${town.founderName} is growing to stage ${town.stage}")
        for (player in people(town)) {
            plugin.townAccess?.giveSoon(player)
            player.sendMessage(Messages.chat("grow.paid", "town" to town.name))
        }
        build(town) { done -> for (player in people(done)) {
            val news = listOf("grow.done") + (if (done.stage == 2) listOf("grow.next-1", "grow.next-2") else if (done.stage == 3) listOf("grow.next-yard", "grow.next-smith", "grow.next-horse", "grow.next-explorer") else listOf("grow.next-market")) + "workers.new-one"
            for (key in news) player.sendMessage(Messages.chat(key, "town" to done.name, "stage" to stageName(done.stage), "direction" to newYard(done, done.stage)))
            plugin.yards?.show(player, done)
        } }
    }

    private fun people(town: Town) = (town.helpers.filter { it.accepted }.map { it.player } + town.founder).mapNotNull(plugin.server::getPlayer)

    // Building.

    private fun build(town: Town, done: (Town) -> Unit) {
        val camp = camps.get(town.camp)
        val world = plugin.server.getWorld(town.world)
        val y = camp?.y
        if (camp == null || world == null || y == null || !building.add(town.id)) return
        builds.change(camp.id) { it.copy(stage = town.stage, spent = town.paid) }
            .thenCompose { build -> ready(world, camp, y, town.stage, build) }
            .thenCompose { build -> construction.openLand(world, camp, y, town.stage, build, builds, sign()).thenCompose { flat ->
                construction.build(world, camp, y, build, town.stage, builds).thenApply { flat + it }
            } }
            .thenCompose { changed -> towns.change(town.id) { it.copy(growing = null) }.thenApply { it to changed } }
            .whenComplete { result, error ->
                building -= town.id
                if (error != null) return@whenComplete plugin.logger.log(Level.SEVERE, "Couldn't finish the buildings of ${town.name}. /femtowns repair or the next start tries again.", error)
                plugin.logger.info("The buildings of ${town.name} are finished (${result.second} blocks)")
                markYards(town)
                // Whoever works in the buildings was sent away while they were built.
                plugin.campStaff?.visit(camp.id)
                result.first?.let(done)
            }
    }

    private fun sign() = listOf("yard.sign-1", "yard.sign-2", "yard.sign-3", "yard.sign-4").map { Messages.text(it) }

    /** So people can find them. Does nothing for a yard that had its posts already. */
    fun markYards(town: Town) {
        val camp = camps.get(town.camp) ?: return
        val world = plugin.server.getWorld(town.world) ?: return
        if (town.stage < 2 || !marking.add(camp.id)) return
        construction.markYards(world, camp, town.stage, builds, sign()).whenComplete { _, error ->
            marking -= camp.id
            if (error != null) plugin.logger.log(Level.WARNING, "Couldn't put posts around the yards of ${town.name}. The next start tries again.", error)
        }
    }

    /** Normally the heights are there. Only a database that was changed by hand misses them. */
    private fun ready(world: World, camp: Camp, y: Int, stage: Int, build: Build): CompletableFuture<Build> =
        if (build.land != null && construction.plots(stage).all { it in build.levels }) CompletableFuture.completedFuture(build)
        else construction.prepare(world, camp, y, stage, build).thenCompose { ready -> builds.change(camp.id) { ready } }

    /** What the server was doing when it stopped. A payment in the middle counts as paid: a free upgrade is better than money for nothing. */
    fun recover() {
        for (town in towns.all()) when (town.growing?.state) {
            Town.Growing.Step.PAYING -> towns.change(town.id) { paid(it) }.whenComplete { now, error ->
                if (error != null || now == null) return@whenComplete plugin.logger.log(Level.SEVERE, "Couldn't finish the upgrade of ${town.name}. The next start tries again.", error)
                plugin.logger.warning("The server stopped while ${town.founderName} was paying for ${town.name} to grow. It grows now. If the money was never taken, it was free.")
                start(now)
            }
            Town.Growing.Step.BUILDING -> start(town)
            // A town from before yards had posts.
            null -> markYards(town)
        }
    }

    /** Puts back what's missing from the town's own buildings. Yards are never touched. False when it's busy or there's nothing to do. */
    fun rebuild(id: Int, done: (Town) -> Unit): CompletableFuture<Boolean> {
        val town = towns.get(id) ?: return CompletableFuture.completedFuture(false)
        if (id in building || id in starting) return CompletableFuture.completedFuture(false)
        if (town.growing?.state == Town.Growing.Step.BUILDING) {
            build(town, done)
            return CompletableFuture.completedFuture(true)
        }
        return towns.change(id) { if (it.stage < 2 || it.growing != null) null else it.copy(growing = Town.Growing(Town.Growing.Step.BUILDING, it.stage, 0)) }
            .thenApply { now -> if (now != null) build(now, done); now != null }
    }

    /** Before the first upgrade it's only remembered. After that everything in the old colour changes. */
    fun colour(player: Player, id: Int, colour: String) {
        val town = towns.get(id)?.takeIf { it.isFounder(player.uniqueId) } ?: return say(player, "town.gone")
        if (town.growing != null || id in starting || id in building) return say(player, "grow.busy-already")
        val old = builds.of(town.camp).colour
        if (old == colour) return
        builds.change(town.camp) { it.copy(colour = colour) }.thenCompose {
            if (town.stage < 2) CompletableFuture.completedFuture(true)
            else rebuild(id) { player.sendMessage(Messages.chat("grow.colour-done")) }
        }.whenComplete { started, error ->
            if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't change the colour of ${town.name}.", error)
            player.sendMessage(Messages.chat(if (error != null || !started) "town.failed" else if (town.stage < 2) "grow.colour-picked" else "grow.colour-busy", "colour" to Messages.text("colour.$colour")))
        }
    }

    private fun say(player: Player, key: String) = player.sendMessage(Messages.chat(key))

    companion object {
        /** The last stage that can be reached for now. */
        const val HIGHEST = 4

        fun stageName(stage: Int) = Messages.text(listOf("stage.camp.short", "stage.homestead.short", "stage.township.short", "stage.market-town.short")[stage - 1])

        /** Where the yard is that comes with [stage], seen from the campfire. A Market Town gets no new one. */
        fun newYard(town: Town, stage: Int) = if (stage == 2) place(town, Plot.FIRST_YARD, "direction.south-east") else place(town, Plot.SECOND_YARD, "direction.north-west")

        /** Where all yards of this town are. */
        fun yards(town: Town) = if (town.stage < 3) newYard(town, 2) else Messages.text("direction.two-yards", "first" to newYard(town, 2), "second" to newYard(town, 3))

        /** With the middle of the yard, so you can walk there with your coordinates on. */
        private fun place(town: Town, yard: Plot, direction: String) = yard.area.let {
            Messages.text("direction.yard", "direction" to Messages.text(direction), "x" to town.x + (it.x.first + it.x.last) / 2, "z" to town.z + (it.z.first + it.z.last) / 2)
        }
    }
}
