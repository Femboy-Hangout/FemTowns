package dev.femtowns.plugin

import dev.femtowns.plugin.bedrock.BedrockForms
import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.TextInput
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.Player

/** `/femtowns`, only for staff. */
class StaffCommand(private val plugin: FemTownsPlugin) : BasicCommand {
    // The permission is off for ops, and the console counts as one; the console may always use it.
    override fun canUse(sender: CommandSender) = sender is ConsoleCommandSender || sender.hasPermission("femtowns.admin")

    override fun suggest(source: CommandSourceStack, args: Array<String>): Collection<String> =
        if (args.size > 1) emptyList() else COMMANDS.filter { it.startsWith(args.firstOrNull().orEmpty(), ignoreCase = true) }

    override fun execute(source: CommandSourceStack, args: Array<String>) {
        val sender = source.sender
        when (args.firstOrNull()?.lowercase()) {
            "reload" -> plugin.server.asyncScheduler.runNow(plugin) { _ -> reload(sender) }
            "menu" -> {
                // The executor, so `/execute as <player> run femtowns menu` opens it for them.
                val player = source.executor as? Player ?: return sender.sendMessage(Messages.chat("admin.players-only"))
                plugin.menus.open(player, testMenu(player))
            }
            "landtest" -> plugin.landTest?.command(sender, args.drop(1)) ?: sender.sendMessage(Messages.chat("admin.not-without-lands"))
            else -> status(sender)
        }
    }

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
        sender.sendMessage(Messages.text("admin.commands"))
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

    private companion object {
        val COMMANDS = listOf("reload", "menu", "landtest")
    }
}
