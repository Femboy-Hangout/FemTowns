package dev.femtowns.plugin.towns

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Pages
import dev.femtowns.plugin.menus.TextInput
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/** What staff can do with towns, from `/femtowns` and from the staff menu. */
class TownStaff(private val plugin: FemTownsPlugin, private val towns: TownRegistry, private val menu: TownMenu) {
    private val actions get() = menu.actions

    val count get() = towns.all().size

    /** Days since the founder was online. Today is 0. */
    private fun away(town: Town): Long =
        if (plugin.server.getPlayer(town.founder) != null) 0 else TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - town.seenAt)

    private fun describe(key: String, town: Town) = Messages.text(
        key, "number" to town.id, "town" to town.name, "player" to town.founderName, "stage" to town.stage, "x" to town.x, "z" to town.z,
        "world" to (plugin.server.getWorld(town.world)?.name ?: "?"), "paid" to "%,d".format(Locale.ENGLISH, town.paid),
        "seen" to away(town).let { days -> if (days >= INACTIVE) Messages.text("admin.towns.long-gone", "days" to days) else Messages.text("admin.towns.seen", "days" to days) },
        "upkeep" to upkeep(town), "purse" to "%,d".format(Locale.ENGLISH, town.upkeep?.purse ?: 0), "weeks" to weeks(town),
        "helpers" to town.helpers.joinToString { if (it.accepted) it.name else "${it.name} (?)" }.ifEmpty { "-" },
        "given" to town.given.entries.joinToString { "${it.value} ${it.key}" }.ifEmpty { "-" },
        "land" to Messages.text(if (plugin.townAccess?.hasLand(town) == true) "admin.towns.land-works" else "admin.towns.land-gone"),
    )

    private fun weeks(town: Town) = town.upkeep?.unpaidWeeks(Instant.now()) ?: 0

    private fun upkeep(town: Town): Component = plugin.upkeep?.takeIf { it.price(town) > 0 }?.state(town) ?: Messages.text("stage.no-upkeep")

    private fun needsUs(town: Town) = town.needsStaff(Instant.now())

    /** For staff in chat and for the console: which town, and what to do about it. */
    fun alert(town: Town): List<Component> = listOf(
        Messages.chat("admin.unpaid.alert", "town" to town.name, "weeks" to weeks(town)), describe("admin.towns.founder", town), describe("admin.towns.place", town),
        Messages.text("admin.unpaid.what-now"), Messages.text("admin.unpaid.commands", "town" to quoted(town.name)),
    )

    private fun details(town: Town) = listOf("admin.towns.founder", "admin.towns.place", "admin.towns.helpers", "admin.towns.stage", "admin.towns.given", "admin.towns.upkeep", "admin.towns.land").map { describe(it, town) }

    // The commands.

    /** By name, or by founder. */
    private fun find(sender: CommandSender, text: String): Town? {
        val town = towns.byName(text) ?: towns.all().firstOrNull { it.founderName.equals(text, ignoreCase = true) }
        if (town == null) sender.sendMessage(Messages.chat("admin.towns.unknown", "town" to text))
        return town
    }

    /** Names with spaces need quotes, and the suggestions have them. */
    private fun townArgument() = Commands.argument("town", StringArgumentType.string()).suggests { _, builder ->
        val typed = builder.remaining.removePrefix("\"")
        towns.all().map { it.name }.filter { it.startsWith(typed, ignoreCase = true) }.take(50)
            .forEach { builder.suggest(quoted(it)) }
        builder.buildFuture()
    }

    /** The game only reads these characters without quotes. */
    private fun quoted(name: String) = if (Regex("[0-9A-Za-z_.+-]+").matches(name)) name else "\"$name\""

    private fun playerArgument() = Commands.argument("player", StringArgumentType.string()).suggests { _, builder ->
        val typed = builder.remaining.removePrefix("\"")
        plugin.server.onlinePlayers.map { it.name }.filter { it.startsWith(typed, ignoreCase = true) }
            .forEach { builder.suggest(quoted(it)) }
        builder.buildFuture()
    }

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.runs(action: (CommandContext<CommandSourceStack>) -> Unit): T =
        executes { action(it); Command.SINGLE_SUCCESS }

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.withTown(action: (CommandSender, Town, CommandContext<CommandSourceStack>) -> Unit): T = runs { context ->
        find(context.source.sender, StringArgumentType.getString(context, "town"))?.let { action(context.source.sender, it, context) }
    }

    private fun days() = Commands.argument("days", IntegerArgumentType.integer(1, 365))

    /** Someone who's online or has been here before. */
    private fun someone(sender: CommandSender, context: CommandContext<CommandSourceStack>): Pair<UUID, String>? {
        val name = StringArgumentType.getString(context, "player")
        val player = plugin.server.getPlayerExact(name) ?: plugin.server.getOfflinePlayerIfCached(name)
        if (player == null) sender.sendMessage(Messages.chat("admin.towns.unknown-player", "player" to name))
        return player?.let { it.uniqueId to (it.name ?: name) }
    }

    fun addTo(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("list").runs { list(it.source.sender, 1) }
            .then(Commands.argument("page", IntegerArgumentType.integer(1)).runs { list(it.source.sender, IntegerArgumentType.getInteger(it, "page")) }))
        root.then(Commands.literal("allow").then(playerArgument().runs { context ->
            val sender = context.source.sender
            someone(sender, context)?.let { (id, name) ->
                towns.allow(id)
                towns.log(sender.name, "let $name claim without waiting")
                sender.sendMessage(Messages.chat("admin.towns.allowed", "player" to name))
            }
        }))
        root.then(Commands.literal("transfer").then(townArgument().then(playerArgument()
            .withTown { sender, town, context -> someone(sender, context)?.let { (_, name) -> sender.sendMessage(Messages.chat("admin.towns.transfer-ask", "town" to town.name, "player" to name)) } }
            .then(Commands.literal("confirm").withTown { sender, town, context -> someone(sender, context)?.let { (id, name) -> actions.transfer(sender, town.id, id, name) } }))))
        root.then(Commands.literal("rename").then(townArgument().then(Commands.argument("name", StringArgumentType.greedyString())
            .withTown { sender, town, context -> actions.rename(sender, town.id, TownNames.clean(StringArgumentType.getString(context, "name").trim('"')), staff = true) })))
        root.then(Commands.literal("helper").then(townArgument()
            .then(Commands.literal("add").then(playerArgument().withTown { sender, town, context ->
                val name = StringArgumentType.getString(context, "player")
                val guest = plugin.server.getPlayerExact(name)
                if (guest == null) sender.sendMessage(Messages.chat("town.not-online", "player" to name)) else actions.invite(sender, town.id, guest, staff = true)
            }))
            .then(Commands.literal("remove").then(playerArgument().withTown { sender, town, context ->
                val name = StringArgumentType.getString(context, "player")
                val helper = town.helpers.firstOrNull { it.name.equals(name, ignoreCase = true) }
                if (helper == null) sender.sendMessage(Messages.chat("town.helper.not-one")) else actions.removeHelper(sender, town.id, helper.player, staff = true)
            }))))
        root.then(Commands.literal("remove").then(townArgument()
            .withTown { sender, town, _ -> sender.sendMessage(Messages.chat("admin.towns.remove-ask", "town" to town.name, "player" to town.founderName)) }
            .then(Commands.literal("confirm").withTown { sender, town, _ -> actions.abandon(sender, town.id, staff = true) })))
        root.then(Commands.literal("setstage").then(townArgument().then(Commands.argument("stage", IntegerArgumentType.integer(2, Upgrades.HIGHEST))
            .withTown { sender, town, context -> sender.sendMessage(Messages.chat("admin.towns.stage-ask", "town" to town.name, "stage" to Upgrades.stageName(IntegerArgumentType.getInteger(context, "stage")))) }
            .then(Commands.literal("confirm").withTown { sender, town, context ->
                val stage = IntegerArgumentType.getInteger(context, "stage")
                val upgrades = plugin.upgrades ?: return@withTown sender.sendMessage(Messages.chat("claim.no-lands"))
                upgrades.setStage(town.id, stage, sender.name).thenAccept { problem ->
                    sender.sendMessage(problem ?: Messages.chat("admin.towns.stage-started", "town" to town.name, "stage" to Upgrades.stageName(stage)))
                }
            }))))
        root.then(Commands.literal("wait").then(townArgument().withTown { sender, town, _ -> leaveAlone(sender, town) }))
        root.then(Commands.literal("skipdays")
            .then(Commands.literal("town").then(townArgument().then(days().withTown { sender, town, context ->
                val days = IntegerArgumentType.getInteger(context, "days")
                plugin.upkeep?.skip(town.id, days)?.whenComplete { now, _ ->
                    plugin.upkeep?.check()
                    sender.sendPlainMessage(if (now == null) "[FemTowns] Nothing changed" else "[FemTowns] It's as if $days days went by for ${town.name}")
                }
            })))
            .then(Commands.literal("camp").then(Commands.argument("number", IntegerArgumentType.integer(1)).then(days().runs { context ->
                val days = IntegerArgumentType.getInteger(context, "days")
                val camp = IntegerArgumentType.getInteger(context, "number")
                val clearing = plugin.clearing
                if (clearing?.of(camp) == null) context.source.sender.sendPlainMessage("[FemTowns] Camp $camp has no yard that's going to be cleared")
                else clearing.skip(camp, days).whenComplete { _, _ ->
                    clearing.check()
                    context.source.sender.sendPlainMessage("[FemTowns] It's as if $days days went by for camp $camp")
                }
            }))))
        root.then(Commands.literal("repair").then(townArgument().withTown { sender, town, _ -> repair(sender, town) }))
    }

    /** `/femtowns info <town>` and `/femtowns tp <town>`, next to what they do for camps. */
    fun infoArgument() = townArgument().withTown { sender, town, _ ->
        sender.sendMessage(Messages.chat("admin.towns.heading", "town" to town.name))
        details(town).forEach(sender::sendMessage)
    }

    fun goArgument() = townArgument().withTown { sender, town, context ->
        (context.source.executor as? Player)?.let { plugin.campStaff?.goTo(it, town.camp) } ?: sender.sendMessage(Messages.chat("admin.players-only"))
    }

    private fun list(sender: CommandSender, page: Int) {
        val all = towns.all().sortedByDescending(::needsUs)
        if (all.isEmpty()) return sender.sendMessage(Messages.chat("admin.towns.none"))
        val pages = (all.size + PAGE - 1) / PAGE
        val shown = page.coerceIn(1, pages)
        sender.sendMessage(Messages.chat("admin.towns.header", "page" to shown, "pages" to pages, "count" to all.size))
        all.drop((shown - 1) * PAGE).take(PAGE).forEach { sender.sendMessage(describe(if (needsUs(it)) "admin.towns.line-unpaid" else "admin.towns.line", it)) }
    }

    /** Safe to do as often as you like. Gives nothing away: only access, the land and the villagers that should be there. */
    private fun repair(sender: CommandSender, town: Town) {
        val access = plugin.townAccess ?: return sender.sendMessage(Messages.chat("admin.not-without-lands"))
        plugin.claiming?.tryAgain(town)
        plugin.campStaff?.visit(town.camp)
        val founder = plugin.server.getPlayer(town.founder)
        (listOf(town.founder) + town.helpers.filter { it.accepted }.map { it.player }).mapNotNull(plugin.server::getPlayer).forEach(access::giveSoon)
        plugin.upgrades?.rebuild(town.id) { sender.sendMessage(Messages.chat("admin.towns.rebuilt", "town" to it.name)) }
        towns.log(sender.name, "repaired the town ${town.name}")
        sender.sendMessage(Messages.chat(if (!access.hasLand(town) && founder == null) "admin.towns.repair-needs-founder" else "admin.towns.repaired", "town" to town.name, "player" to town.founderName))
    }

    // The menu.

    fun menu(player: Player, page: Int = 0) {
        // Towns staff have to decide about go first, and then whoever has been gone longest.
        val all = towns.all().sortedWith(compareByDescending(::needsUs).thenByDescending(::away))
        val pages = ((all.size + Choices.MOST - 1) / Choices.MOST).coerceAtLeast(1)
        val shown = page.coerceIn(0, pages - 1)
        plugin.menus.open(player, Choices(
            title = Messages.text("admin.towns.menu-title"),
            text = listOf(Messages.text("admin.towns.menu-heading"), if (all.isEmpty()) Messages.text("admin.towns.none") else Messages.text("admin.towns.menu-count", "count" to all.size, "most" to plugin.settings.towns.mostOnServer)),
            icon = Material.BELL,
            buttons = all.drop(shown * Choices.MOST).take(Choices.MOST).map { town -> 
                val unpaid = needsUs(town)
                Button(if (unpaid) describe("admin.unpaid.menu-name", town) else Component.text(town.name), if (unpaid) Material.REDSTONE_BLOCK else Material.BELL,
                    describe(if (unpaid) "admin.unpaid.menu-hint" else "admin.towns.menu-hint", town), details(town)) { one(player, town.id, shown) }
            },
            pages = Pages(shown, pages) { menu(player, it) },
            onBack = { plugin.campStaff?.menu(player) },
        ))
    }

    /** The permission can be gone by now: forms stay open for a long time. */
    private fun asStaff(player: Player, action: () -> Unit) = if (player.hasPermission("femtowns.admin")) action() else player.closeInventory()

    private fun sure(player: Player, back: () -> Unit, title: Component, text: List<Component>, yes: Component, action: () -> Unit) =
        plugin.menus.open(player, Confirm(title, listOf(title) + text, yes, Messages.text("admin.towns.keep"), onNo = back, onYes = { asStaff(player, action) }))

    private fun give(player: Player, town: Town, back: () -> Unit) = Button(Messages.text("admin.towns.give-button"), Material.PLAYER_HEAD, Messages.text("admin.towns.give-hint")) {
        menu.pickPlayer(player, "admin.towns.give-button", { !town.isFounder(it.uniqueId) }, back) { to ->
            sure(player, back, Messages.text("admin.towns.give-title", "town" to town.name, "player" to to.name), emptyList(), Messages.text("admin.towns.give-yes")) { actions.transfer(player, town.id, to.uniqueId, to.name) }
        }
    }

    private fun leaveAlone(sender: CommandSender, town: Town) {
        plugin.upkeep?.leaveAlone(town.id, sender.name)?.whenComplete { now, error ->
            sender.sendMessage(Messages.chat(if (error != null) "town.failed" else if (now == null) "admin.unpaid.not-needed" else "admin.unpaid.waiting", "town" to town.name, "weeks" to Upkeep.WEEKS_UNTIL_STAFF))
        } ?: sender.sendMessage(Messages.chat("admin.not-without-lands"))
    }

    /** What to do with a town nobody pays for. */
    private fun unpaid(player: Player, id: Int, page: Int) {
        val town = towns.get(id) ?: return player.sendMessage(Messages.chat("town.gone"))
        val back = { unpaid(player, id, page) }
        plugin.menus.open(player, Choices(
            title = Messages.text("admin.unpaid.button"),
            text = listOf(describe("admin.unpaid.menu-hint", town)) + details(town),
            icon = Material.REDSTONE_BLOCK,
            buttons = listOf(
                Button(Messages.text("admin.unpaid.wait-button"), Material.CLOCK, Messages.text("admin.unpaid.wait-hint", "weeks" to Upkeep.WEEKS_UNTIL_STAFF)) { asStaff(player) { leaveAlone(player, town) } },
                Button(Messages.text("admin.unpaid.sell-button"), Material.EMERALD, Messages.text("admin.unpaid.sell-hint")) {
                    sure(player, back, Messages.text("admin.unpaid.sell-title", "town" to town.name), listOf(Messages.text("admin.towns.remove-text")), Messages.text("admin.unpaid.sell-yes")) { actions.abandon(player, id, staff = true) }
                },
                give(player, town, back),
                Button(Messages.text("admin.camps.remove-button"), Material.BARRIER, Messages.text("admin.unpaid.remove-hint")) {
                    sure(player, back, Messages.text("admin.towns.remove-title", "town" to town.name), listOf(Messages.text("admin.unpaid.remove-text"), Messages.text("admin.camps.remove-text-2")), Messages.text("admin.camps.remove-yes")) {
                        actions.abandon(player, id, staff = true) { plugin.campStaff?.remove(player, town.camp, confirmed = true) }
                    }
                },
            ),
            onBack = { one(player, id, page) },
        ))
    }

    private fun one(player: Player, id: Int, page: Int) {
        val town = towns.get(id) ?: return player.sendMessage(Messages.chat("town.gone"))
        val back = { one(player, id, page) }
        plugin.menus.open(player, Choices(
            title = Component.text(town.name),
            text = listOf(Messages.text("town.heading", "town" to town.name)) + details(town),
            icon = Material.BELL,
            buttons = listOfNotNull(
                if (!needsUs(town)) null else Button(Messages.text("admin.unpaid.button"), Material.REDSTONE_BLOCK, describe("admin.unpaid.menu-hint", town)) { unpaid(player, id, page) },
                Button(Messages.text("admin.camps.go-button"), Material.ENDER_PEARL, Messages.text("admin.camps.go-hint")) { plugin.campStaff?.goTo(player, town.camp) },
                Button(Messages.text("town.rename-button"), Material.NAME_TAG, Messages.text("admin.towns.rename-hint")) {
                    plugin.menus.open(player, TextInput(
                        title = Messages.text("town.name.title"), text = emptyList(), label = Messages.text("town.name.label"), start = town.name, maxLength = TownNames.LONGEST, onClose = back,
                    ) { asStaff(player) { actions.rename(player, id, TownNames.clean(it), staff = true) } })
                },
                give(player, town, back),
                Button(Messages.text("admin.towns.helpers-button"), Material.WRITABLE_BOOK, Messages.text("town.helpers-hint", "count" to town.helpers.size, "most" to plugin.settings.towns.helpers)) { helpers(player, id, page) },
                Button(Messages.text("admin.towns.repair-button"), Material.ANVIL, Messages.text("admin.towns.repair-hint")) { asStaff(player) { repair(player, towns.get(id) ?: town) } },
                Button(Messages.text("admin.camps.remove-button"), Material.BARRIER, Messages.text("admin.camps.remove-hint")) {
                    sure(player, back, Messages.text("admin.towns.remove-title", "town" to town.name), listOf(Messages.text("admin.towns.remove-text")), Messages.text("admin.camps.remove-yes")) { actions.abandon(player, id, staff = true) }
                },
            ),
            onBack = { menu(player, page) },
        ))
    }

    private fun helpers(player: Player, id: Int, page: Int) {
        val town = towns.get(id) ?: return player.sendMessage(Messages.chat("town.gone"))
        val back = { helpers(player, id, page) }
        plugin.menus.open(player, Choices(
            title = Messages.text("admin.towns.helpers-button"),
            text = listOf(Messages.text("town.heading", "town" to town.name)),
            icon = Material.WRITABLE_BOOK,
            buttons = town.helpers.take(Choices.MOST - 1).map { helper ->
                Button(Component.text(helper.name), Material.PLAYER_HEAD, Messages.text(if (helper.accepted) "town.helper.is-one" else "town.helper.waiting")) {
                    plugin.menus.open(player, Confirm(
                        title = Messages.text("town.helper.remove-title", "player" to helper.name), text = listOf(Messages.text("town.helper.remove-title", "player" to helper.name)),
                        yes = Messages.text("town.helper.remove-yes"), no = Messages.text("menu.back"), onNo = back,
                        onYes = { asStaff(player) { actions.removeHelper(player, id, helper.player, staff = true) } },
                    ))
                }
            } + Button(Messages.text("town.helper.add-button"), Material.LIME_DYE, Messages.text("town.helper.add-hint")) {
                menu.pickPlayer(player, "town.helper.add-button", { !town.isFounder(it.uniqueId) && town.helpers.none { helper -> helper.player == it.uniqueId } }, back) { asStaff(player) { actions.invite(player, id, it, staff = true) } }
            },
            onBack = { one(player, id, page) },
        ))
    }

    private companion object {
        const val PAGE = 8
        /** Days a founder has to be gone before the list says so in red. */
        const val INACTIVE = 45
    }
}
