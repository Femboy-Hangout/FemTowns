package dev.femtowns.plugin

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.femtowns.plugin.bedrock.BedrockForms
import dev.femtowns.plugin.buildings.Land
import dev.femtowns.plugin.camps.CampStaff
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.TextInput
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import org.bukkit.DyeColor
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.Player

/**
 * `/femtowns`, only for staff. Every subcommand is its own node, so the game knows them: it lists them while typing
 * and only marks words red that don't exist. Bedrock gets the same list through Geyser.
 */
class StaffCommand(private val plugin: FemTownsPlugin) {
    fun node(): LiteralCommandNode<CommandSourceStack> = camps().also { plugin.townStaff?.addTo(it) }.build()

    private fun camps(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("femtowns")
        // The permission is off for ops, and the console counts as one; the console may always use it.
        .requires { it.sender is ConsoleCommandSender || it.sender.hasPermission("femtowns.admin") }
        .runs { status(it.source.sender) }
        .then(Commands.literal("reload").runs { context ->
            val sender = context.source.sender
            plugin.server.asyncScheduler.runNow(plugin) { _ -> reload(sender) }
        })
        .then(Commands.literal("testmenu").runs { context ->
            // The executor, so `/execute as <player> run femtowns testmenu` opens it for them.
            val player = context.source.executor as? Player
            if (player == null) context.source.sender.sendMessage(Messages.chat("admin.players-only"))
            else plugin.menus.open(player, testMenu(player))
        })
        .then(Commands.literal("testsmith")
            .runs { context -> player(context)?.let { plugin.smith.open(it) } }
            .then(Commands.literal("market").runs { context ->
                player(context)?.let { plugin.smith.open(it, plugin.settings.smith.marketTownDiscount) }
            }))
        .then(landTest())
        .then(buildTest())
        .then(Commands.literal("menu").runs { context ->
            player(context)?.let { player -> camps(context)?.menu(player) }
        })
        .then(Commands.literal("camps")
            .runs { camps(it)?.list(it.source.sender, 1) }
            .then(Commands.argument("page", IntegerArgumentType.integer(1))
                .runs { camps(it)?.list(it.source.sender, IntegerArgumentType.getInteger(it, "page")) }))
        .then(Commands.literal("info").runs { context -> player(context)?.let { camps(context)?.info(it) } }
            .also { info -> plugin.townStaff?.let { info.then(it.infoArgument()) } })
        .then(Commands.literal("tp").then(number().runs { context ->
            player(context)?.let { camps(context)?.goTo(it, IntegerArgumentType.getInteger(context, "number")) }
        }).also { tp -> plugin.townStaff?.let { tp.then(it.goArgument()) } })
        .then(Commands.literal("findcamp").runs { context -> player(context)?.let { camps(context)?.findNew(it) } })
        .then(Commands.literal("spawncamp")
            .runs { context -> player(context)?.let { camps(context)?.spawn(it) } }
            .then(Commands.literal("anyway").runs { context -> player(context)?.let { camps(context)?.spawn(it, anyway = true) } }))
        .then(Commands.literal("removecamp").then(number()
            .runs { remove(it, confirmed = false) }
            .then(Commands.literal("confirm").runs { remove(it, confirmed = true) })))

    /** A camp's number, with the known ones as suggestions. */
    private fun number() = Commands.argument("number", IntegerArgumentType.integer(1)).suggests { _, builder ->
        plugin.campStaff?.numbers().orEmpty().filter { it.toString().startsWith(builder.remaining) }.take(50).forEach(builder::suggest)
        builder.buildFuture()
    }

    private fun remove(context: CommandContext<CommandSourceStack>, confirmed: Boolean) {
        camps(context)?.remove(context.source.sender, IntegerArgumentType.getInteger(context, "number"), confirmed)
    }

    private fun player(context: CommandContext<CommandSourceStack>): Player? = context.source.executor as? Player
        ?: null.also { context.source.sender.sendMessage(Messages.chat("admin.players-only")) }

    private fun camps(context: CommandContext<CommandSourceStack>): CampStaff? = plugin.campStaff
        ?: null.also { context.source.sender.sendMessage(Messages.chat("admin.camps.not-without-database")) }

    /** In a town it only checks what's there. */
    private fun buildTest(): LiteralArgumentBuilder<CommandSourceStack> {
        val test = Commands.literal("buildtest")
        val number = number()
        for (land in Land.entries) number.then(Commands.literal(land.name.lowercase()).runs { buildTest(it, land, "light_blue") }.also { node ->
            for (colour in DyeColor.entries.map { it.name.lowercase() }) node.then(Commands.literal(colour).runs { buildTest(it, land, colour) })
        })
        return test.then(number)
    }

    private fun buildTest(context: CommandContext<CommandSourceStack>, land: Land, colour: String) {
        val number = IntegerArgumentType.getInteger(context, "number")
        val camp = plugin.campStaff?.camp(number)
        val sender = context.source.sender
        if (camp == null) sender.sendPlainMessage("[FemTowns] There's no camp $number")
        else plugin.buildingTest.run(sender, camp, land, colour)
    }

    private fun landTest(): LiteralArgumentBuilder<CommandSourceStack> {
        val landTest = Commands.literal("landtest").runs { landTest(it) }
        for (action in listOf("create", "status", "delete")) {
            landTest.then(Commands.literal(action).runs { landTest(it, action) }
                .then(Commands.argument("player", StringArgumentType.word())
                    .suggests { _, builder ->
                        plugin.server.onlinePlayers.map { it.name }
                            .filter { it.startsWith(builder.remaining, ignoreCase = true) }
                            .forEach(builder::suggest)
                        builder.buildFuture()
                    }
                    .runs { landTest(it, action, StringArgumentType.getString(it, "player")) }))
        }
        val at = listOf("x", "y", "z")
        return landTest.then(Commands.literal("block")
            .then(Commands.argument("x", IntegerArgumentType.integer())
                .then(Commands.argument("y", IntegerArgumentType.integer())
                    .then(Commands.argument("z", IntegerArgumentType.integer()).runs { context ->
                        // Works without Lands too.
                        val (x, y, z) = at.map { IntegerArgumentType.getInteger(context, it) }
                        plugin.buildingTest.tellBlock(context.source.sender, x, y, z)
                    }))))
    }

    private fun landTest(context: CommandContext<CommandSourceStack>, vararg args: String) {
        val sender = context.source.sender
        plugin.landTest?.command(sender, args.toList()) ?: sender.sendMessage(Messages.chat("admin.not-without-lands"))
    }

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.runs(action: (CommandContext<CommandSourceStack>) -> Unit): T =
        executes { action(it); Command.SINGLE_SUCCESS }

    private fun reload(sender: CommandSender) = try {
        plugin.reloadFiles()
        sender.sendMessage(Messages.chat("admin.reloaded"))
    } catch (e: FemTownsPlugin.BrokenFile) {
        sender.sendMessage(Messages.chat("admin.reload-failed", "file" to e.file, "problem" to e.problem.lines().first()))
        plugin.logger.warning("There's a mistake in ${e.file}, so nothing was reloaded: ${e.problem}")
    }

    private fun status(sender: CommandSender) {
        val lands: Component = when (plugin.landsState) {
            FemTownsPlugin.LandsState.WORKS ->
                Messages.text("admin.lands-works", "version" to (plugin.server.pluginManager.getPlugin("Lands")?.pluginMeta?.version ?: "?"))
            FemTownsPlugin.LandsState.MISSING -> Messages.text("admin.lands-missing")
            FemTownsPlugin.LandsState.DOESNT_FIT -> Messages.text("admin.lands-doesnt-fit")
        }
        val bedrock: Component = when (val status = plugin.forms.status()) {
            is BedrockForms.Status.Works -> Messages.text("admin.bedrock-works", "plugins" to status.plugins)
            is BedrockForms.Status.Broken -> Messages.text("admin.bedrock-broken", "problem" to status.problem)
            BedrockForms.Status.TurnedOff -> Messages.text("admin.bedrock-off")
            BedrockForms.Status.NotInstalled -> Messages.text("admin.bedrock-missing")
        }
        val database = if (plugin.database != null) Messages.text("admin.database-works") else Messages.text("admin.database-broken")
        sender.sendMessage(Messages.chat("admin.status-header", "version" to plugin.pluginMeta.version))
        sender.sendMessage(Messages.text("admin.status-lands", "lands" to lands))
        sender.sendMessage(Messages.text("admin.status-bedrock", "bedrock" to bedrock))
        sender.sendMessage(Messages.text("admin.status-database", "database" to database))
        val economy = plugin.money.name
        sender.sendMessage(Messages.text("admin.status-money", "money" to
            if (economy != null) Messages.text("admin.money-works", "economy" to economy) else Messages.text("admin.money-missing")))
        val camps = plugin.campStaff
        sender.sendMessage(Messages.text("admin.status-camps", "camps" to when {
            camps == null -> Messages.text("admin.database-broken")
            !camps.works -> Messages.text("admin.camps.no-data-pack")
            else -> camps.counts().let { (known, found) -> Messages.text("admin.camps-work", "known" to known, "found" to found) }
        }))
        plugin.townStaff?.let { sender.sendMessage(Messages.text("admin.status-towns", "count" to it.count, "most" to plugin.settings.towns.mostOnServer)) }
        sender.sendMessage(Messages.text("admin.commands"))
        sender.sendMessage(Messages.text("admin.commands-towns"))
    }

    /** One of every kind of screen, to try on Java and Bedrock. Goes away once there are real menus (milestone 3). */
    private fun testMenu(player: Player): Choices = Choices(
        title = Messages.text("admin.test.title"),
        text = listOf(Messages.text("admin.test.text")),
        buttons = listOf(
            Button(Messages.text("admin.test.question-button"), Material.OAK_SIGN, Messages.text("admin.test.question-hint")) {
                plugin.menus.open(player, Confirm(
                    title = Messages.text("admin.test.question-title"),
                    text = listOf(Messages.text("admin.test.question-text")),
                    yes = Messages.text("admin.test.yes-button"),
                    no = Messages.text("admin.test.no-button"),
                    onNo = { player.sendMessage(Messages.chat("admin.test.said-no")) },
                    onYes = { player.sendMessage(Messages.chat("admin.test.said-yes")) },
                ))
            },
            Button(Messages.text("admin.test.typing-button"), Material.NAME_TAG, Messages.text("admin.test.typing-hint")) {
                plugin.menus.open(player, TextInput(
                    title = Messages.text("admin.test.typing-title"),
                    text = emptyList(),
                    label = Messages.text("admin.test.typing-label"),
                    onClose = { player.sendMessage(Messages.chat("admin.test.closed-typing")) },
                    onText = { player.sendMessage(Messages.chat("admin.test.typed", "text" to it)) },
                ))
            },
        ),
    )
}
