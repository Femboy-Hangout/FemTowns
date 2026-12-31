package dev.femtowns.plugin.storage

import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.logging.Level

/**
 * What someone got from us lately. It's in the same file as their inventory and saved in one go, so after a crash it always
 * says for sure if they have something. The database alone can't: the server can stop right between the two.
 */
class Receipts(private val plugin: Plugin) {
    private val key = NamespacedKey(plugin, "got")

    private fun all(player: Player) = player.persistentDataContainer.get(key, PersistentDataType.STRING).orEmpty().split(';').filter(String::isNotEmpty)

    fun has(player: Player, id: String) = id in all(player)

    /** Right after giving it, on the player's thread. From here on it's in their inventory for good. */
    fun sign(player: Player, id: String) {
        player.persistentDataContainer.set(key, PersistentDataType.STRING, (all(player) + id).takeLast(KEEP).joinToString(";"))
        runCatching { player.saveData() }.onFailure { plugin.logger.log(Level.WARNING, "Couldn't save ${player.name} after they got something.", it) }
    }

    private companion object {
        /** Only the last one matters, but a few can be on their way at once. */
        const val KEEP = 20
    }
}
