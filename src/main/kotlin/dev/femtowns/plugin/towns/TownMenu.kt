package dev.femtowns.plugin.towns

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.buildings.Build
import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.camps.Camp
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Fact
import dev.femtowns.plugin.menus.Pages
import dev.femtowns.plugin.menus.TextInput
import net.kyori.adventure.text.Component
import org.bukkit.DyeColor
import org.bukkit.Material
import org.bukkit.entity.Player
import java.util.Locale

/** What the camp leader and `/town` show: what a camp is, what every stage gives, buying one, and running your town. */
class TownMenu(private val plugin: FemTownsPlugin, private val towns: TownRegistry, private val camps: CampRegistry, val actions: TownActions) {
    private enum class Stage(val icon: Material, val label: String, val lines: List<Pair<Material, String>>) {
        CAMP(Material.CAMPFIRE, "stage.camp.name", listOf(Material.GRASS_BLOCK to "stage.camp.land", Material.PLAYER_HEAD to "stage.camp.folk")),
        HOMESTEAD(Material.OAK_LOG, "stage.homestead.name", listOf(Material.OAK_DOOR to "stage.homestead.houses", Material.OAK_FENCE to "stage.homestead.yard", Material.IRON_AXE to "stage.homestead.a-worker")),
        TOWNSHIP(Material.ANVIL, "stage.township.name", listOf(Material.SMITHING_TABLE to "stage.township.smith", Material.SADDLE to "stage.township.horses", Material.COMPASS to "stage.township.explorer", Material.OAK_DOOR to "stage.township.houses", Material.OAK_FENCE to "stage.township.yard")),
        MARKET_TOWN(Material.BELL, "stage.market-town.name", listOf(Material.IRON_PICKAXE to "stage.market-town.workers", Material.DIAMOND to "stage.market-town.trader", Material.FILLED_MAP to "stage.market-town.explorer", Material.COOKED_BEEF to "stage.market-town.meals", Material.BELL to "stage.market-town.houses")),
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
        val price = plugin.claiming?.price(camp) ?: plugin.settings.claim
        val built = plugin.builds?.of(camp)?.stage ?: 1
        open(player, Choices(
            title = Messages.text("claim.title"),
            text = listOfNotNull(
                Messages.text("claim.hello"), if (built > 1) Messages.text("claim.built", "stage" to Messages.text(Stage.entries[built - 1].label)) else null,
                Messages.text("claim.hello-2", "cost" to cost(price)), weekly(built),
            ),
            icon = Material.CAMPFIRE,
            buttons = listOf(
                Button(Messages.text("claim.what-button"), Material.BOOK, Messages.text("claim.what-hint")) { explain(player) { offer(player, camp) } },
                Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { offer(player, camp) } },
                Button(Messages.text("claim.buy-button"), Material.EMERALD, cost(price)) { check(player, here) },
            ),
        ))
    }

    private fun explain(player: Player, back: () -> Unit): Unit = open(player, Choices(
        title = Messages.text("claim.what-button"),
        text = listOf("claim.what-1", "claim.what-2", "claim.what-grow", "claim.what-4").map { Messages.text(it) },
        icon = Material.BOOK,
        buttons = listOf(Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { explain(player, back) } }),
        onBack = back,
    ))

    private fun money(stage: Stage) = plugin.settings.growing(stage.ordinal + 1).money

    private fun upkeep(stage: Int) = plugin.settings.upkeep.of(stage)

    /** What they'll pay every week, before they pay for the rest. Null when it's free. */
    private fun weekly(stage: Int): Component? = upkeep(stage).takeIf { it > 0 }?.let { Messages.text("upkeep.before", "price" to price(it)) }

    private fun about(stage: Stage): List<Fact> = listOfNotNull(
        Fact(Material.GOLD_INGOT, Messages.text("stage.costs", "cost" to if (stage == Stage.CAMP) cost() else Messages.text("stage.money-and-materials", "price" to price(money(stage))))),
    ) + stage.lines.map { (icon, line) -> Fact(icon, Messages.text(line)) } +
        Fact(Material.CLOCK, upkeep(stage.ordinal + 1).let { if (it == 0) Messages.text("stage.no-upkeep") else Messages.text("stage.upkeep", "price" to price(it)) })

    /** All four next to each other. [town] is their own, if they have one. */
    private fun stages(player: Player, town: Town?, back: () -> Unit) {
        val current = town?.stage
        fun name(stage: Stage) = if (current == stage.ordinal + 1) Messages.text("stage.yours", "stage" to Messages.text(stage.label)) else Messages.text(stage.label)
        open(player, Choices(
            title = Messages.text("stage.title"),
            text = listOf(Messages.text("stage.heading"), Messages.text("stage.heading-2")),
            icon = Material.CHEST,
            buttons = Stage.entries.map { stage ->
                val hint = if (stage == Stage.CAMP) cost() else Messages.text("stage.money-and-materials", "price" to price(money(stage)))
                // Bedrock doesn't see the lore, so pressing it shows the same on its own page.
                Button(name(stage), stage.icon, hint, about(stage).map { it.text }) {
                    // The next one is where they can do something about it.
                    if (town != null && stage.ordinal == town.stage && plugin.upgrades?.canGrow(town) == true) return@Button grow(player, town.id)
                    val facts = about(stage)
                    open(player, Choices(title = Messages.text(stage.label), text = listOf(name(stage)) + facts.map { it.text }, buttons = emptyList(), icon = stage.icon, facts = facts, onBack = { stages(player, town, back) }))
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
        val needs = claiming!!.needs(player, camp)
        val price = claiming.price(camp.id)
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
            text = listOfNotNull(
                Messages.text("claim.sure", "town" to name),
                Messages.text("claim.sure-cost", "cost" to cost(price)), weekly(plugin.builds?.of(camp.id)?.stage ?: 1),
                Messages.text("claim.sure-land"),
                Messages.text("claim.sure-yard"),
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
        text = listOf(Messages.text("town.helper.invite-text", "player" to town.founderName, "town" to town.name), Messages.text("town.helper.can-do")),
        icon = Material.WRITABLE_BOOK,
        buttons = listOf(
            Button(Messages.text("town.helper.accept"), Material.LIME_WOOL) { actions.accept(player, town.id) },
            Button(Messages.text("town.helper.decline"), Material.RED_WOOL) { if (towns.get(town.id)?.isInvited(player.uniqueId) == true) actions.removeHelper(player, town.id, player.uniqueId) },
        ),
        onBack = { main(player) },
    ))

    /** Someone who gave up a town and can still keep its yard as it is. */
    private fun keepYard(player: Player, camp: Int): Button? {
        val at = plugin.clearing?.of(camp)?.at ?: return null
        val here = camps.get(camp) ?: return null
        val days = Claiming.daysLeft((at - System.currentTimeMillis()).coerceAtLeast(1))
        return Button(Messages.text("clearing.stop-button"), Material.CHEST_MINECART, Messages.text("clearing.stop-hint", "x" to here.x, "z" to here.z, "days" to days)) {
            open(player, Confirm(
                title = Messages.text("clearing.stop-title"), text = listOf(Messages.text("clearing.stop-title"), Messages.text("clearing.stop-text")),
                yes = Messages.text("clearing.stop-yes"), no = Messages.text("menu.back"), onNo = { main(player) }, onYes = { plugin.clearing?.stop(player, camp) },
            ))
        }
    }

    private fun none(player: Player): Unit = open(player, Choices(
        title = Messages.text("town.none-title"),
        text = listOf("town.none-1", "town.none-2", "town.none-3").map { Messages.text(it) } + Messages.text("claim.hello-2", "cost" to cost()),
        icon = Material.CAMPFIRE,
        buttons = listOf(
            Button(Messages.text("claim.what-button"), Material.BOOK, Messages.text("claim.what-hint")) { explain(player) { none(player) } },
            Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("claim.get-hint")) { stages(player, null) { none(player) } },
        ) + plugin.clearing?.askedBy(player.uniqueId).orEmpty().take(5).mapNotNull { keepYard(player, it) },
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
            ) + listOfNotNull(plugin.upkeep?.takeIf { it.price(town) > 0 }?.state(town)) + when {
                town.growing != null -> listOf(Messages.text("grow.now"))
                town.stage < 2 -> listOf(Messages.text("yard.menu-later"))
                else -> listOf(Messages.text("yard.menu", "direction" to Upgrades.yards(town.stage)))
            },
            icon = stage.icon,
            buttons = listOfNotNull(
                if (town.growing != null || plugin.upgrades?.canGrow(town) != true) null
                else Button(Messages.text("grow.button", "stage" to Upgrades.stageName(town.stage + 1)), Material.OAK_LOG, Messages.text("grow.hint", "percent" to plugin.upgrades!!.materials(town).percent)) { grow(player, id) },
                if (town.stage < 2) null else Button(Messages.text("yard.button"), Material.OAK_FENCE, Messages.text("yard.hint")) {
                    player.sendMessage(Messages.chat(if (player.world.uid == town.world) "yard.shown" else "yard.wrong-world", "direction" to Upgrades.yards(town.stage)))
                    plugin.yards?.show(player, town)
                },
                if (!founder || town.stage < 2) null else colourButton(player, town) { town(player, id) },
                plugin.upkeep?.takeIf { it.price(town) > 0 }?.let { Button(Messages.text("upkeep.button"), Material.GOLD_INGOT, it.state(town)) { purse(player, id) } },
                plugin.workers?.takeIf { town.stage >= 2 }?.let { Button(Messages.text("workers.title"), Material.IRON_AXE, it.hint(town)) { it.all(player, id) { town(player, id) } } },
                Button(Messages.text("town.stages-button"), Material.CHEST, Messages.text("town.stages-hint")) { stages(player, town) { town(player, id) } },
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

    /** What the town pays every week, and putting money in for it. Helpers can too. */
    private fun purse(player: Player, id: Int) {
        val town = find(player, id, founder = false) ?: return
        val keeper = plugin.upkeep ?: return
        val price = keeper.price(town)
        val upkeep = keeper.of(town)
        val room = upkeep.room(price.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val balance = plugin.money.balance(player.uniqueId) ?: 0
        val week = minOf(price, room)
        fun put(amount: Int, label: String, icon: Material) = Button(Messages.text(label, "price" to price(amount)), icon,
            Messages.text("claim.have", "have" to plugin.money.format(balance.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()))) { keeper.fill(player, id, amount) { purse(player, id) } }
        open(player, Choices(
            title = Messages.text("upkeep.title"),
            text = listOf(
                Messages.text("upkeep.heading", "price" to price(price)),
                Messages.text("upkeep.inside", "have" to price(upkeep.purse.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()), "most" to price(price * Upkeep.WEEKS_AHEAD)),
                keeper.state(town),
                Messages.text("upkeep.when-empty"),
                Messages.text("upkeep.stays-in"),
            ),
            icon = Material.GOLD_INGOT,
            buttons = listOfNotNull(
                if (week > 0) put(week, "upkeep.put-week", Material.GOLD_NUGGET) else Button(Messages.text("upkeep.full-button"), Material.LIME_DYE) { purse(player, id) },
                if (room > week) put(room, "upkeep.put-all", Material.GOLD_BLOCK) else null,
            ),
            onBack = { town(player, id) },
        ))
    }

    private fun colourButton(player: Player, town: Town, back: () -> Unit): Button {
        val colour = plugin.builds?.of(town.camp)?.colour ?: Build.FIRST_COLOUR
        return Button(Messages.text("grow.colour-button"), wool(colour), Messages.text("colour.$colour")) { colours(player, town.id, back) }
    }

    private fun wool(colour: String) = Material.valueOf("${colour.uppercase(Locale.ROOT)}_WOOL")

    private fun colours(player: Player, id: Int, back: () -> Unit) {
        find(player, id, founder = true) ?: return
        open(player, Choices(
            title = Messages.text("grow.colour-button"),
            text = listOf(Messages.text("grow.colour-text")),
            icon = Material.WHITE_BANNER,
            buttons = DyeColor.entries.map { it.name.lowercase(Locale.ROOT) }.map { colour ->
                Button(Messages.text("colour.$colour"), wool(colour)) { plugin.upgrades?.colour(player, id, colour) }
            },
            onBack = back,
        ))
    }

    /** Everything the next stage needs, and one button for each thing. [expected] is the town as it will be once the last hand-in is saved. */
    private fun grow(player: Player, id: Int, expected: Town? = null) {
        val town = expected ?: find(player, id, founder = false) ?: return
        val upgrades = plugin.upgrades ?: return player.sendMessage(Messages.chat("claim.no-lands"))
        if (town.growing != null || !upgrades.canGrow(town)) return player.sendMessage(Messages.chat("grow.busy-already"))
        val founder = town.isFounder(player.uniqueId)
        val next = town.stage + 1
        val price = upgrades.cost(town).money
        val balance = plugin.money.balance(player.uniqueId) ?: 0
        val handIn = upgrades.materials(town)
        val ready = handIn.isComplete && (!founder || balance >= price)
        val materials = handIn.needs.map { (material, need) ->
            val what = Messages.text("grow.$material", "have" to need - handIn.missing(material), "need" to need)
            val enough = handIn.missing(material) == 0
            Button(Messages.text(if (enough) "claim.enough" else "claim.missing", "what" to what), Needed.of(material).icon,
                if (enough) Messages.text("grow.complete") else Messages.text("grow.hand-in", "count" to upgrades.carries(player, material))) {
                if (find(player, id, founder = false) != null) grow(player, id, upgrades.handIn(player, id, next, material))
            }
        }
        open(player, Choices(
            title = Messages.text("grow.title", "stage" to Upgrades.stageName(next)),
            text = listOf(
                Messages.text(if (!handIn.isComplete) "grow.text" else if (!founder) "grow.ready-helper" else if (ready) "grow.ready" else "grow.need-money"),
                Messages.text("grow.text-2"),
            ),
            icon = Material.OAK_DOOR,
            buttons = listOfNotNull(
                Button(Messages.text("claim.get-button"), Material.CHEST, Messages.text("grow.get-hint")) { gets(player, id) },
                if (founder) colourButton(player, town) { grow(player, id) } else null,
            ) + materials + listOfNotNull(
                Button(Messages.text(if (balance >= price) "claim.enough" else "claim.missing", "what" to price(price)), Material.GOLD_INGOT,
                    if (founder) Messages.text("claim.have", "have" to plugin.money.format(balance.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())) else Messages.text("grow.founder-pays")) { grow(player, id) }
                    .takeIf { founder || !handIn.isComplete },
                if (founder && ready) Button(Messages.text("grow.build-button"), Material.EMERALD, Messages.text("grow.build-hint")) { sureToGrow(player, id, next, price) } else null,
            ),
            onBack = { town(player, id) },
        ))
    }

    private fun gets(player: Player, id: Int) {
        val stage = Stage.entries[(find(player, id, founder = false) ?: return).stage.coerceAtMost(Stage.entries.lastIndex)]
        val facts = about(stage)
        open(player, Choices(title = Messages.text(stage.label), text = facts.map { it.text }, buttons = emptyList(), icon = stage.icon, facts = facts, onBack = { grow(player, id) }))
    }

    private fun sureToGrow(player: Player, id: Int, stage: Int, price: Int) {
        val town = find(player, id, founder = true) ?: return
        open(player, Confirm(
            title = Messages.text("grow.sure-title"),
            text = listOfNotNull(
                Messages.text("grow.sure", "town" to town.name, "stage" to Upgrades.stageName(stage), "price" to price(price)), weekly(stage),
                Messages.text("grow.sure-gone"),
                if (stage == 4) Messages.text("grow.sure-yards-stay") else Messages.text(if (stage == 2) "grow.sure-yard" else "grow.sure-second-yard", "direction" to Upgrades.newYard(stage)),
                Messages.text("grow.sure-colour", "colour" to Messages.text("colour.${plugin.builds?.of(town.camp)?.colour ?: Build.FIRST_COLOUR}")),
            ),
            yes = Messages.text("claim.sure-yes", "price" to price(price)),
            no = Messages.text("claim.sure-no"),
            onNo = { player.sendMessage(Messages.chat("grow.nothing-paid")) },
            onYes = { plugin.upgrades?.pay(player, id, stage, price) },
        ))
    }

    private fun helpers(player: Player, id: Int) {
        val town = find(player, id, founder = true) ?: return
        val most = plugin.settings.towns.helpers
        open(player, Choices(
            title = Messages.text("town.helpers-button"),
            text = listOf(Messages.text("town.helpers-hint", "count" to town.helpers.size, "most" to most), Messages.text("town.helper.can-do")),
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

    /** What happens to the yard, if there is one, and then it asks twice. */
    fun abandon(player: Player, id: Int) {
        val town = find(player, id, founder = true) ?: return
        if (plugin.clearing?.isPossible(town) != true) return sureToLeave(player, id, clear = false)
        open(player, Choices(
            title = Messages.text("town.leave-title", "town" to town.name),
            text = listOf(Messages.text("clearing.question"), Messages.text("clearing.question-2")),
            icon = Material.BARRIER,
            buttons = listOf(
                Button(Messages.text("clearing.leave-button"), Material.OAK_FENCE, Messages.text("clearing.leave-hint")) { sureToLeave(player, id, clear = false) },
                Button(Messages.text("clearing.clear-button"), Material.TNT, Messages.text("clearing.clear-hint", "days" to Clearing.DAYS)) { sureToLeave(player, id, clear = true) },
            ),
            onBack = { town(player, id) },
        ))
    }

    private fun sureToLeave(player: Player, id: Int, clear: Boolean) {
        val town = find(player, id, founder = true) ?: return
        val no = { player.sendMessage(Messages.chat("town.kept", "town" to town.name)) }
        open(player, Confirm(
            title = Messages.text("town.leave-title", "town" to town.name),
            text = listOfNotNull(
                Messages.text("town.leave-text"), if (clear) Messages.text("clearing.sure") else Messages.text("town.leave-text-2"),
                if (clear) Messages.text("clearing.sure-2", "days" to Clearing.DAYS) else null,
                town.upkeep?.purse?.takeIf { it > 0 }?.let { Messages.text("upkeep.lost", "have" to price(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())) },
                if (plugin.workers?.haveSomething(town) == true) Messages.text("workers.lost") else null,
                Messages.text("town.leave-text-3", "days" to plugin.settings.towns.daysUntilNextClaim),
            ),
            yes = Messages.text("town.leave-yes"), no = Messages.text("town.leave-no"), onNo = no,
            onYes = {
                open(player, Confirm(
                    title = Messages.text("town.leave-really"),
                    text = listOf(Messages.text("town.leave-last", "town" to town.name)),
                    yes = Messages.text("town.leave-really-yes"), no = Messages.text("town.leave-no"), onNo = no,
                    onYes = { if (find(player, id, founder = true) != null) actions.abandon(player, id, clear = clear) },
                ))
            },
        ))
    }
}
