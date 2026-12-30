package dev.femtowns.plugin.economy

import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.logging.Level

/**
 * [Money] through VaultUnlocked. FemTowns also runs without it, so this never names one of its classes: those live in
 * [VaultBridge], which is only touched when the plugin is enabled.
 */
class ServerMoney(private val plugin: Plugin) : Money {
    override val name: String? get() = ask(null) { VaultBridge.name(plugin.server) }

    override fun balance(player: UUID): Long? = ask(null) { VaultBridge.balance(plugin, player) }

    override fun take(player: UUID, amount: Int): Money.Paid {
        require(amount > 0) { "Can't take $amount" }
        return ask(Money.Paid.NOT_WORKING) { VaultBridge.take(plugin, player, amount) }
    }

    override fun give(player: UUID, amount: Int): Boolean {
        require(amount > 0) { "Can't give $amount" }
        return ask(false) { VaultBridge.give(plugin, player, amount) }
    }

    override fun format(amount: Int): String = ask(null) { VaultBridge.format(plugin, amount) } ?: amount.toString()

    /** Throwable, because a VaultUnlocked that doesn't fit throws linkage errors. */
    private fun <T> ask(otherwise: T, question: () -> T): T {
        if (!plugin.server.pluginManager.isPluginEnabled("Vault")) return otherwise
        return try {
            question()
        } catch (e: Throwable) {
            plugin.logger.log(Level.SEVERE, "The economy didn't answer properly.", e)
            otherwise
        }
    }
}
