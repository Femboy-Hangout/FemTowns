package dev.femtowns.plugin.towns

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.femtowns.plugin.Messages
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import org.bukkit.Server
import org.bukkit.entity.Player

/** `/town`: the same as clicking the mayor, from anywhere. Everything in the menu that needs a name can be typed too. */
class TownCommand(private val server: Server, private val towns: TownRegistry, private val menu: TownMenu) {
    private fun player(context: CommandContext<CommandSourceStack>) = context.source.sender as Player

    /** Their own town. Nearly always there's one: with more, the menu asks which. */
    private fun own(player: Player): Town? = towns.foundedBy(player.uniqueId).let { mine ->
        when (mine.size) {
            1 -> mine.first()
            0 -> null.also { player.sendMessage(Messages.chat("town.not-founder")) }
            else -> null.also { menu.main(player) }
        }
    }

    // Bedrock names can have spaces, so the name is everything that's left.
    private fun name() = Commands.argument("player", StringArgumentType.greedyString())

    fun node(): LiteralCommandNode<CommandSourceStack> = Commands.literal("town")
        .requires { it.sender is Player && it.sender.hasPermission("femtowns.use") }
        .executes { menu.main(player(it)); Command.SINGLE_SUCCESS }
        .then(Commands.literal("abandon").executes { context ->
            val player = player(context)
            own(player)?.let { menu.abandon(player, it.id) }
            Command.SINGLE_SUCCESS
        })
        .then(Commands.literal("helper")
            .then(Commands.literal("add").then(name().suggests { context, builder ->
                val asking = context.source.sender as? Player
                server.onlinePlayers.filter { asking?.canSee(it) == true && it != asking && it.name.startsWith(builder.remaining, ignoreCase = true) }.forEach { builder.suggest(it.name) }
                builder.buildFuture()
            }.executes { context ->
                val player = player(context)
                val name = StringArgumentType.getString(context, "player")
                own(player)?.let { town ->
                    val guest = server.getPlayerExact(name)?.takeIf(player::canSee)
                    if (guest == null) player.sendMessage(Messages.chat("town.not-online", "player" to name)) else menu.actions.invite(player, town.id, guest)
                }
                Command.SINGLE_SUCCESS
            }))
            .then(Commands.literal("remove").then(name().suggests { context, builder ->
                (context.source.sender as? Player)?.let { towns.foundedBy(it.uniqueId) }.orEmpty().flatMap { it.helpers }
                    .filter { it.name.startsWith(builder.remaining, ignoreCase = true) }.forEach { builder.suggest(it.name) }
                builder.buildFuture()
            }.executes { context ->
                val player = player(context)
                val name = StringArgumentType.getString(context, "player")
                own(player)?.let { town ->
                    val helper = town.helpers.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    if (helper == null) player.sendMessage(Messages.chat("town.helper.not-one")) else menu.actions.removeHelper(player, town.id, helper.player)
                }
                Command.SINGLE_SUCCESS
            })))
        .build()
}
