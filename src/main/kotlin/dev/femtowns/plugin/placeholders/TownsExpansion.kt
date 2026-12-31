package dev.femtowns.plugin.placeholders

import dev.femtowns.plugin.FemTownsPlugin
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.towns.Upgrades
import me.clip.placeholderapi.expansion.PlaceholderExpansion
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.OfflinePlayer

/**
 * `%femtowns_<name>%` for scoreboards, the tab list and chat, all without colours. Only loaded when PlaceholderAPI is there. Asked
 * from any thread and very often, so it only reads what's in memory.
 */
class TownsExpansion(private val plugin: FemTownsPlugin) : PlaceholderExpansion() {
    override fun getIdentifier() = "femtowns"
    override fun getAuthor() = "FemTowns"
    override fun getVersion(): String = plugin.pluginMeta.version
    /** Or `/papi reload` forgets it. */
    override fun persist() = true

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        val key = params.lowercase()
        val towns = plugin.towns ?: return if (key in KEYS) "" else null
        if (key == "total") return towns.all().size.toString()
        if (key.startsWith("here")) {
            val at = player?.player?.location
            return of(key.removePrefix("here").removePrefix("_").ifEmpty { "town" }.takeIf { it in ABOUT_A_TOWN } ?: return null, at?.let { towns.at(it.world.uid, it.blockX, it.blockZ) })
        }
        if (key !in KEYS) return null
        val own = player?.uniqueId?.let { towns.foundedBy(it).firstOrNull() ?: towns.helpedBy(it).firstOrNull() }
        return when (key) {
            "has_town" -> (own != null).toString()
            "role" -> if (own == null) "" else if (own.isFounder(player.uniqueId)) "founder" else "helper"
            else -> of(key, own)
        }
    }

    /** Empty without a town, so a scoreboard can leave the line out. */
    private fun of(key: String, town: Town?): String = if (town == null) "" else when (key) {
        "town" -> town.name
        "founder" -> town.founderName
        "stage" -> plain(Upgrades.stageName(town.stage))
        "stage_number" -> town.stage.toString()
        "helpers" -> town.helpers.count { it.accepted }.toString()
        "paused" -> town.isPaused.toString()
        else -> error("Nobody made $key")
    }

    private fun plain(text: Component) = PlainTextComponentSerializer.plainText().serialize(text)

    private companion object {
        val ABOUT_A_TOWN = setOf("town", "founder", "stage", "stage_number", "helpers", "paused")
        val KEYS = ABOUT_A_TOWN + setOf("has_town", "role", "total")
    }
}
