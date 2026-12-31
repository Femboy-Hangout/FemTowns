package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import net.kyori.adventure.text.Component
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/** Changes to a town that both its founder and staff can make. Everything is checked here, whoever asks. Tells [CommandSender] what came of it. */
class TownActions(private val plugin: FemTownsPlugin, private val towns: TownRegistry) {
    private fun log(by: CommandSender, staff: Boolean, what: String) = if (staff) by.name to what else null

    /** Runs [then] when it's saved, and tells them when it couldn't be. */
    private fun CompletableFuture<Town?>.answer(to: CommandSender, nothing: Component?, then: (Town) -> Unit) {
        whenComplete { town, error ->
            when {
                error != null -> {
                    plugin.logger.log(Level.SEVERE, "Couldn't change a town.", error)
                    to.sendMessage(Messages.chat("town.failed"))
                }
                town != null -> then(town)
                nothing != null -> to.sendMessage(nothing)
            }
        }
    }

    fun invite(by: CommandSender, id: Int, guest: Player, staff: Boolean = false) {
        val most = plugin.settings.towns.helpers
        val town = towns.get(id) ?: return by.sendMessage(Messages.chat("town.gone"))
        val problem = when {
            town.isFounder(guest.uniqueId) -> "town.helper.is-founder"
            town.helpers.any { it.player == guest.uniqueId } -> "town.helper.already"
            town.helpers.size >= most -> "town.helper.full"
            else -> null
        }
        if (problem != null) return by.sendMessage(Messages.chat(problem, "player" to guest.name, "most" to most))
        towns.change(id, log(by, staff, "invited ${guest.name} to the town ${town.name}")) { now ->
            if (now.helpers.size >= most || now.isFounder(guest.uniqueId) || now.helpers.any { it.player == guest.uniqueId }) null
            else now.copy(helpers = now.helpers + Town.Helper(guest.uniqueId, guest.name))
        }.answer(by, null) {
            by.sendMessage(Messages.chat("town.helper.asked", "player" to guest.name))
            guest.sendMessage(Messages.chat("town.helper.invited", "player" to it.founderName, "town" to it.name))
        }
    }

    fun accept(player: Player, id: Int) = towns.change(id) { town ->
        if (!town.isInvited(player.uniqueId)) null
        else town.copy(helpers = town.helpers.map { if (it.player == player.uniqueId) it.copy(accepted = true, name = player.name) else it })
    }.answer(player, Messages.chat("town.helper.no-invite")) { town ->
        plugin.townAccess?.giveSoon(player)
        player.sendMessage(Messages.chat("town.helper.joined", "town" to town.name))
        plugin.server.getPlayer(town.founder)?.sendMessage(Messages.chat("town.helper.accepted", "player" to player.name))
    }

    /** Also for an invite nobody answered, and for a helper who stops themselves. */
    fun removeHelper(by: CommandSender, id: Int, helper: UUID, staff: Boolean = false) {
        val name = towns.get(id)?.helpers?.firstOrNull { it.player == helper }?.name ?: return by.sendMessage(Messages.chat("town.helper.not-one"))
        val self = (by as? Player)?.uniqueId == helper
        towns.change(id, log(by, staff, "removed $name from the town ${towns.get(id)?.name}")) { town ->
            town.copy(helpers = town.helpers.filter { it.player != helper })
        }.answer(by, Messages.chat("town.helper.not-one")) { town ->
            plugin.townAccess?.take(town, helper)
            if (self) {
                by.sendMessage(Messages.chat("town.helper.stopped", "town" to town.name))
                plugin.server.getPlayer(town.founder)?.sendMessage(Messages.chat("town.helper.left", "player" to name))
            } else {
                by.sendMessage(Messages.chat("town.helper.removed", "player" to name))
                plugin.server.getPlayer(helper)?.sendMessage(Messages.chat("town.helper.stopped", "town" to town.name))
            }
        }
    }

    /** Why this name can't be used, or null. [id] is the town that wants it, if there is one. */
    fun nameProblem(name: String, id: Int? = null): Component? = when (TownNames.problem(name, plugin.settings.towns.badWords)) {
        TownNames.Problem.LENGTH -> Messages.text("town.name.length", "shortest" to TownNames.SHORTEST, "longest" to TownNames.LONGEST)
        TownNames.Problem.CHARACTERS -> Messages.text("town.name.characters")
        TownNames.Problem.BAD_WORD -> Messages.text("town.name.refused")
        null -> if (towns.byName(name).let { it != null && it.id != id }) Messages.text("town.name.taken") else null
    }

    /** Days until the founder can change the name again, or null when they can. */
    fun renameWait(town: Town): Long? {
        val left = (town.renamedAt ?: return null) + TimeUnit.DAYS.toMillis(plugin.settings.towns.daysBetweenRenames.toLong()) - System.currentTimeMillis()
        return if (left > 0) Claiming.daysLeft(left) else null
    }

    /** Staff don't have to wait, and don't make the founder wait either. */
    fun rename(by: CommandSender, id: Int, name: String, staff: Boolean = false) {
        val town = towns.get(id) ?: return by.sendMessage(Messages.chat("town.gone"))
        if (!staff) renameWait(town)?.let { return by.sendMessage(Messages.chat("town.name.wait", "days" to it)) }
        nameProblem(name, id)?.let { return by.sendMessage(Messages.chat("town.name.problem", "why" to it)) }
        if (town.name == name) return by.sendMessage(Messages.chat("town.name.same"))
        towns.rename(id, name, if (staff) null else System.currentTimeMillis(), log(by, staff, "renamed the town ${town.name} to $name"))
            .answer(by, Messages.chat("town.name.problem", "why" to Messages.text("town.name.taken"))) {
                plugin.townAccess?.rename(it)
                by.sendMessage(Messages.chat("town.name.changed", "town" to it.name))
            }
    }

    /** [clear]: its yards get cleared, see [Clearing]. */
    fun abandon(by: CommandSender, id: Int, staff: Boolean = false, clear: Boolean = false, then: () -> Unit = {}) {
        val town = towns.get(id) ?: return by.sendMessage(Messages.chat("town.gone"))
        if (town.growing != null) return by.sendMessage(Messages.chat("grow.busy-already"))
        val claiming = plugin.claiming ?: return by.sendMessage(Messages.chat("claim.no-lands"))
        // Before the land is gone: if the server stops in between, they still have to wait.
        if (!staff) towns.left(town.founder, System.currentTimeMillis())
        val clearing = plugin.clearing?.takeIf { it.isPossible(town) }
        // This too: afterwards the camp is for sale, and someone could build in the yard already.
        val decided = clearing?.decide(town, clear)?.thenApply { } ?: CompletableFuture.completedFuture(Unit)
        decided.thenCompose { claiming.abandon(town, by.name) }.whenComplete { done, error ->
            if (error != null) plugin.logger.log(Level.SEVERE, "Couldn't remove the town ${town.name} completely. The next start tries again.", error)
            if (done == false) clearing?.decide(town, false)
            if (done != true) return@whenComplete by.sendMessage(Messages.chat("town.failed"))
            by.sendMessage(Messages.chat("town.left", "town" to town.name))
            if (clear && clearing != null) {
                by.sendMessage(Messages.chat("clearing.planned", "days" to Clearing.DAYS))
                clearing.check()
            } else for (helper in town.helpers.filter { it.accepted }) plugin.server.getPlayer(helper.player)?.sendMessage(Messages.chat("town.helper.town-gone", "town" to town.name))
            then()
        }
    }

    fun transfer(by: CommandSender, id: Int, to: UUID, name: String) {
        val town = towns.get(id) ?: return by.sendMessage(Messages.chat("town.gone"))
        if (town.isFounder(to)) return by.sendMessage(Messages.chat("admin.towns.already-founder", "player" to name))
        if (towns.foundedBy(to).size >= plugin.settings.towns.perPlayer) return by.sendMessage(Messages.chat("admin.towns.has-town", "player" to name))
        towns.change(id, by.name to "gave the town ${town.name} of ${town.founderName} to $name") {
            it.copy(founder = to, founderName = name, helpers = it.helpers.filter { helper -> helper.player != to }, seenAt = System.currentTimeMillis(),
                // Whoever gets it hasn't missed any weeks.
                upkeep = it.upkeep?.let { old -> if (old.paused) old.copy(due = Instant.now()) else old }, weeksTold = -1, staffWait = 0)
        }.answer(by, null) { now ->
            plugin.townAccess?.take(now, town.founder)
            plugin.server.getPlayer(to)?.let { player ->
                plugin.townAccess?.giveSoon(player)
                player.sendMessage(Messages.chat("town.yours-now", "town" to now.name))
            }
            plugin.server.getPlayer(town.founder)?.sendMessage(Messages.chat("town.given-away", "town" to now.name, "player" to name))
            by.sendMessage(Messages.chat("admin.towns.transferred", "town" to now.name, "player" to name))
        }
    }
}
