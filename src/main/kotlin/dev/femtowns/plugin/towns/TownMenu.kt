package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.camps.Camp
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Pages
import dev.femtowns.plugin.menus.TextInput
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import java.util.Locale

/** What the camp leader and `/town` show: what a camp is, what every stage gives, buying one, and running your town. */
class TownMenu(private val plugin: FemTownsPlugin, private val towns: TownRegistry, private val camps: CampRegistry, val actions: TownActions) {
    /** [money] and [upkeep] of the later stages are only shown for now, nobody can pay them yet. */
    private enum class Stage(val icon: Material, val label: String, val lines: List<String>, val money: Int, val upkeep: Int) {
        CAMP(Material.CAMPFIRE, "stage.camp.name", listOf("stage.camp.land", "stage.camp.folk"), 0, 0),
        HOMESTEAD(Material.OAK_LOG, "stage.homestead.name", listOf("stage.homestead.yard", "stage.homestead.worker"), 2_500, 150),
        TOWNSHIP(Material.ANVIL, "stage.township.name", listOf("stage.township.yard", "stage.township.folk"), 7_500, 300),
        MARKET_TOWN(Material.BELL, "stage.market-town.name", listOf("stage.market-town.workers", "stage.market-town.trader"), 20_000, 600),
    }

    private fun open(player: Player, screen: dev.femtowns.plugin.menus.Screen) = plugin.menus.open(player, screen)

    private fun price(amount: Int): String = if (plugin.money.name == null) "%,d".format(Locale.ENGLISH, amount) else plugin.money.format(amount)

    // The camp leader.

    /** Someone clicked, tapped or hit the leader. */
    fun leader(player: Player, camp: Camp) {
        val town = towns.atCamp(camp.id)
        when {
            town == null -> offer(player, camp.id)
            town.state != Town.State.ACTIVE -> player.sendMessage(Messages.chat("claim.taken-now"))
            town.isFounder(player.uniqueId) || town.isHelper(player.uniqueId) -> town(player, town.id)
            else -> player.sendMessage(Messages.chat("town.mayor-says", "town" to town.name, "player" to town.founderName))
        }
    }

    private fun cost(claim: Settings.Claim = plugin.settings.claim) = Messages.text("claim.cost", "price" to price(claim.money), "bread" to claim.bread)

    private fun offer(player: Player, camp: Int) {
        val here = camps.get(camp)?.takeUnless { it.removed } ?: return
        open(player, Choices(
            title = Messages.text("claim.title"),
            text = listOf(Messages.text("claim.hello"), Messages.text("claim.hello-2", "cost" to cost())),
            icon = Material.CAMPFIRE,
            buttons = listOf(
                Button(Messages.text("claim.what-button"), Material.BOOK, Messages.text("claim.what-hint")) { explain(player) { offer(player, camp) } },
                Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { offer(player, camp) } },
                Button(Messages.text("claim.buy-button"), Material.EMERALD, cost()) { check(player, here) },
            ),
        ))
    }

    private fun explain(player: Player, back: () -> Unit): Unit = open(player, Choices(
        title = Messages.text("claim.what-button"),
        text = listOf("claim.what-1", "claim.what-2", "claim.what-3", "claim.what-4").map { Messages.text(it) },
        icon = Material.BOOK,
        buttons = listOf(Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { explain(player, back) } }),
        onBack = back,
    ))

    private fun about(stage: Stage): List<Component> = listOfNotNull(
        if (stage == Stage.CAMP) Messages.text("stage.costs", "cost" to cost())
        else Messages.text("stage.costs", "cost" to Messages.text("stage.money-and-materials", "price" to price(stage.money))),
    ) + stage.lines.map { Messages.text(it) } + listOfNotNull(
        if (stage.upkeep == 0) Messages.text("stage.no-upkeep") else Messages.text("stage.upkeep", "price" to price(stage.upkeep)),
        if (stage == Stage.CAMP) null else Messages.text("stage.later"),
    )

    /** All four next to each other. [current] is the stage of their own town. */
    private fun stages(player: Player, current: Int?, back: () -> Unit) {
        fun name(stage: Stage) = if (current == stage.ordinal + 1) Messages.text("stage.yours", "stage" to Messages.text(stage.label)) else Messages.text(stage.label)
        open(player, Choices(
            title = Messages.text("stage.title"),
            text = listOf(Messages.text("stage.heading"), Messages.text("stage.heading-2")),
            icon = Material.CHEST,
            buttons = Stage.entries.map { stage ->
                val hint = if (stage == Stage.CAMP) cost() else Messages.text("stage.money-and-materials", "price" to price(stage.money))
                // Bedrock doesn't see the lore, so pressing it shows the same on its own page.
                Button(name(stage), stage.icon, hint, about(stage)) {
                    open(player, Choices(title = Messages.text(stage.label), text = listOf(name(stage)) + about(stage), buttons = emptyList(), icon = stage.icon, onBack = { stages(player, current, back) }))
                }
            },
            onBack = back,
        ))
    }

    /** What they need and have, one button each, so it's all visible without hovering over the book. */
    private fun check(player: Player, camp: Camp) {
        val back = { offer(player, camp.id) }
        val claiming = plugin.claiming
        val problem = if (claiming == null) Messages.text("claim.no-lands") else claiming.problem(player, camp)
        if (problem != null) return open(player, Choices(
            title = Messages.text("claim.buy-title"), text = listOf(Messages.text("claim.cant-now"), problem), buttons = emptyList(), icon = Material.BARRIER, onBack = back,
        ))
        val needs = claiming!!.needs(player)
        val price = plugin.settings.claim
        fun need(icon: Material, enough: Boolean, what: Component, have: Component) =
            Button(Messages.text(if (enough) "claim.enough" else "claim.missing", "what" to what), icon, have) { check(player, camp) }
        open(player, Choices(
            title = Messages.text("claim.buy-title"),
            text = listOf(Messages.text(if (needs.enough) "claim.ready" else "claim.not-ready")),
            icon = if (needs.enough) Material.LIME_DYE else Material.RED_DYE,
            buttons = listOfNotNull(
                need(Material.GOLD_INGOT, needs.balance >= needs.money, Messages.text("claim.need-money", "price" to price(needs.money)),
                    Messages.text("claim.have", "have" to plugin.money.format(needs.balance.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()))),
                need(Material.BREAD, needs.hasBread >= needs.bread, Messages.text("claim.need-bread", "bread" to needs.bread), Messages.text("claim.have", "have" to needs.hasBread)),
                needs.hours?.let { need(Material.CLOCK, false, Messages.text("claim.need-hours", "hours" to it), Messages.text("claim.have-hours", "hours" to needs.hasHours)) },
                if (needs.enough) Button(Messages.text("claim.name-button"), Material.NAME_TAG, Messages.text("claim.name-hint")) { askName(player, camp, price) } else null,
            ),
            onBack = back,
        ))
    }

    private fun nameWindow(player: Player, start: String, problem: Component?, id: Int?, back: () -> Unit, then: (String) -> Unit): Unit = open(player, TextInput(
        title = Messages.text("town.name.title"),
        text = listOfNotNull(problem, Messages.text("town.name.rules", "shortest" to TownNames.SHORTEST, "longest" to TownNames.LONGEST)),
        label = Messages.text("town.name.label"),
        start = start,
        maxLength = TownNames.LONGEST,
        onClose = back,
    ) { typed ->
        val name = TownNames.clean(typed)
        val wrong = actions.nameProblem(name, id)
        if (wrong != null) nameWindow(player, name, wrong, id, back, then) else then(name)
    })

    private fun askName(player: Player, camp: Camp, price: Settings.Claim): Unit = nameWindow(player, "", null, null, { check(player, camp) }) { name ->
        open(player, Confirm(
            title = Messages.text("claim.sure-title"),
            text = listOf(
                Messages.text("claim.sure", "town" to name),
                Messages.text("claim.sure-cost", "cost" to cost(price)),
                Messages.text("claim.sure-land"),
                Messages.text("claim.sure-build"),
                Messages.text("claim.sure-refund"),
            ),
            yes = Messages.text("claim.sure-yes", "price" to price(price.money)),
            no = Messages.text("claim.sure-no"),
            onNo = { player.sendMessage(Messages.chat("claim.nothing-paid")) },
            onYes = { plugin.claiming?.buy(player, camps.get(camp.id) ?: camp, name, price) },
        ))
    }

    // /town.

    /** Straight into their town, or a list when there's more than one or an invite waiting. */
    fun main(player: Player) {
        val id = player.uniqueId
        val mine = towns.foundedBy(id) + towns.helpedBy(id)
        val invites = towns.invitesOf(id)
        if (mine.isEmpty() && invites.isEmpty()) return none(player)
        if (mine.size == 1 && invites.isEmpty()) return town(player, mine.first().id)
        open(player, Choices(
            title = Messages.text("town.list-title"),
            text = listOf(Messages.text("town.list-heading")),
            icon = Material.BELL,
            buttons = (mine.map { town ->
                Button(Component.text(town.name), Material.CAMPFIRE, Messages.text(if (town.isFounder(id)) "town.you-founded" else "town.you-help", "player" to town.founderName)) { town(player, town.id) }
            } + invites.map { town ->
                Button(Messages.text("town.helper.invite-button", "town" to town.name), Material.WRITABLE_BOOK, Messages.text("town.helper.invite-hint", "player" to town.founderName)) { answerInvite(player, town) }
            }).take(Choices.MOST),
        ))
    }

    private fun answerInvite(player: Player, town: Town): Unit = open(player, Choices(
        title = Messages.text("town.helper.invite-button", "town" to town.name),
        text = listOf(Messages.text("town.helper.invite-text", "player" to town.founderName, "town" to town.name), Messages.text("town.helper.can")),
        icon = Material.WRITABLE_BOOK,
        buttons = listOf(
            Button(Messages.text("town.helper.accept"), Material.LIME_WOOL) { actions.accept(player, town.id) },
            Button(Messages.text("town.helper.decline"), Material.RED_WOOL) { if (towns.get(town.id)?.isInvited(player.uniqueId) == true) actions.removeHelper(player, town.id, player.uniqueId) },
        ),
        onBack = { main(player) },
    ))

    private fun none(player: Player): Unit = open(player, Choices(
        title = Messages.text("town.none-title"),
        text = listOf("town.none-1", "town.none-2", "town.none-3").map { Messages.text(it) } + Messages.text("claim.hello-2", "cost" to cost()),
        icon = Material.CAMPFIRE,
        buttons = listOf(
            Button(Messages.text("claim.what-button"), Material.BOOK, Messages.text("claim.what-hint")) { explain(player) { none(player) } },
            Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { none(player) } },
        ),
    ))

    /** Tells them when it's gone, so callers can stop. Menus stay open for a long time, so every page asks this again. */
    private fun find(player: Player, id: Int, founder: Boolean): Town? {
        val town = towns.get(id)?.takeIf { it.isFounder(player.uniqueId) || !founder && it.isHelper(player.uniqueId) }
        if (town == null) player.sendMessage(Messages.chat("town.gone"))
        return town
    }

    fun town(player: Player, id: Int) {
        val town = find(player, id, founder = false) ?: return
        val founder = town.isFounder(player.uniqueId)
        val stage = Stage.entries[(town.stage - 1).coerceIn(Stage.entries.indices)]
        open(player, Choices(
            title = Component.text(town.name),
            text = listOf(
                Messages.text("town.heading", "town" to town.name),
                Messages.text("town.stage", "stage" to Messages.text(stage.label)),
                Messages.text("town.founder", "player" to town.founderName),
                Messages.text("town.place", "x" to town.x, "z" to town.z),
                Messages.text("town.no-building"),
            ),
            icon = stage.icon,
            buttons = listOfNotNull(
                Button(Messages.text("town.stages-button"), Material.CHEST, Messages.text("town.stages-hint")) { stages(player, town.stage) { town(player, id) } },
                if (!founder) null else Button(Messages.text("town.helpers-button"), Material.PLAYER_HEAD, Messages.text("town.helpers-hint", "count" to town.helpers.size, "most" to plugin.settings.towns.helpers)) { helpers(player, id) },
                if (!founder) null else Button(Messages.text("town.rename-button"), Material.NAME_TAG, Messages.text("town.rename-hint", "days" to plugin.settings.towns.daysBetweenRenames)) { rename(player, id) },
                if (!founder) null else Button(Messages.text("town.leave-button"), Material.BARRIER, Messages.text("town.leave-hint")) { abandon(player, id) },
                if (founder) null else Button(Messages.text("town.helper.stop-button"), Material.BARRIER, Messages.text("town.helper.stop-hint")) {
                    open(player, Confirm(
                        title = Messages.text("town.helper.stop-title", "town" to town.name),
                        text = listOf(Messages.text("town.helper.stop-title", "town" to town.name)),
                        yes = Messages.text("town.helper.stop-button"), no = Messages.text("menu.back"),
                        onNo = { town(player, id) }, onYes = { actions.removeHelper(player, id, player.uniqueId) },
                    ))
                },
            ),
        ))
    }

    private fun helpers(player: Player, id: Int) {
        val town = find(player, id, founder = true) ?: return
        val most = plugin.settings.towns.helpers
        open(player, Choices(
            title = Messages.text("town.helpers-button"),
            text = listOf(Messages.text("town.helpers-hint", "count" to town.helpers.size, "most" to most), Messages.text("town.helper.can")),
            icon = Material.PLAYER_HEAD,
            buttons = town.helpers.take(Choices.MOST - 1).map { helper ->
                Button(Component.text(helper.name), Material.PLAYER_HEAD, Messages.text(if (helper.accepted) "town.helper.is-one" else "town.helper.waiting")) {
                    open(player, Confirm(
                        title = Messages.text("town.helper.remove-title", "player" to helper.name),
                        text = listOf(Messages.text("town.helper.remove-title", "player" to helper.name)),
                        yes = Messages.text("town.helper.remove-yes"), no = Messages.text("menu.back"),
                        onNo = { helpers(player, id) }, onYes = { if (find(player, id, founder = true) != null) actions.removeHelper(player, id, helper.player) },
                    ))
                }
            } + listOfNotNull(if (town.helpers.size >= most) null else Button(Messages.text("town.helper.add-button"), Material.LIME_DYE, Messages.text("town.helper.add-hint")) {
                pickPlayer(player, "town.helper.add-button", { it.uniqueId != player.uniqueId && town.helpers.none { helper -> helper.player == it.uniqueId } }, { helpers(player, id) }) {
                    if (find(player, id, founder = true) != null) actions.invite(player, id, it)
                }
            }),
            onBack = { town(player, id) },
        ))
    }

    /** Everyone online, as a list, so nobody has to type a name. */
    fun pickPlayer(player: Player, title: String, fits: (Player) -> Boolean, back: () -> Unit, page: Int = 0, then: (Player) -> Unit) {
        val all = plugin.server.onlinePlayers.filter { player.canSee(it) && fits(it) }.sortedBy { it.name.lowercase(Locale.ROOT) }
        val pages = ((all.size + Choices.MOST - 1) / Choices.MOST).coerceAtLeast(1)
        val shown = page.coerceIn(0, pages - 1)
        open(player, Choices(
            title = Messages.text(title),
            text = listOf(Messages.text(if (all.isEmpty()) "town.nobody-online" else "town.pick-player")),
            icon = Material.PLAYER_HEAD,
            buttons = all.drop(shown * Choices.MOST).take(Choices.MOST).map { other ->
                Button(Component.text(other.name), Material.PLAYER_HEAD) { if (other.isOnline) then(other) else player.sendMessage(Messages.chat("town.not-online", "player" to other.name)) }
            },
            pages = Pages(shown, pages) { pickPlayer(player, title, fits, back, it, then) },
            onBack = back,
        ))
    }

    private fun rename(player: Player, id: Int) {
        val town = find(player, id, founder = true) ?: return
        actions.renameWait(town)?.let { return player.sendMessage(Messages.chat("town.name.wait", "days" to it)) }
        nameWindow(player, town.name, null, id, { town(player, id) }) { if (find(player, id, founder = true) != null) actions.rename(player, id, it) }
    }

    /** Asks twice. */
    fun abandon(player: Player, id: Int) {
        val town = find(player, id, founder = true) ?: return
        val no = { player.sendMessage(Messages.chat("town.kept", "town" to town.name)) }
        open(player, Confirm(
            title = Messages.text("town.leave-title", "town" to town.name),
            text = listOf(Messages.text("town.leave-text"), Messages.text("town.leave-text-2"), Messages.text("town.leave-text-3", "days" to plugin.settings.towns.daysUntilNextClaim)),
            yes = Messages.text("town.leave-yes"), no = Messages.text("town.leave-no"), onNo = no,
            onYes = {
                open(player, Confirm(
                    title = Messages.text("town.leave-really"),
                    text = listOf(Messages.text("town.leave-last", "town" to town.name)),
                    yes = Messages.text("town.leave-really-yes"), no = Messages.text("town.leave-no"), onNo = no,
                    onYes = { if (find(player, id, founder = true) != null) actions.abandon(player, id) },
                ))
            },
        ))
    }
}
