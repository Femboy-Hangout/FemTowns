package dev.femtowns.plugin.economy

import net.milkbowl.vault2.economy.Economy
import org.bukkit.Server
import org.bukkit.plugin.Plugin
import java.math.BigDecimal
import java.util.UUID

/** Only touch this when Vault is enabled. */
internal object VaultBridge {
    /** Looked up every time: the economy can start after FemTowns, or be reloaded. */
    private fun economy(server: Server): Economy? = server.servicesManager.load(Economy::class.java)?.takeIf { it.isEnabled }

    fun name(server: Server): String? = economy(server)?.name

    fun balance(plugin: Plugin, player: UUID): Long? = economy(plugin.server)?.balance(plugin.name, player)?.toLong()

    fun take(plugin: Plugin, player: UUID, amount: Int): Money.Paid {
        val economy = economy(plugin.server) ?: return Money.Paid.NOT_WORKING
        val price = BigDecimal(amount)
        if (!economy.has(plugin.name, player, price)) return Money.Paid.TOO_LITTLE
        // Only this answer counts: the money can be gone since the line above.
        return if (economy.withdraw(plugin.name, player, price).transactionSuccess()) Money.Paid.YES else Money.Paid.NOT_WORKING
    }

    fun give(plugin: Plugin, player: UUID, amount: Int): Boolean =
        economy(plugin.server)?.deposit(plugin.name, player, BigDecimal(amount))?.transactionSuccess() == true

    fun format(plugin: Plugin, amount: Int): String? = economy(plugin.server)?.format(plugin.name, BigDecimal(amount))
}
