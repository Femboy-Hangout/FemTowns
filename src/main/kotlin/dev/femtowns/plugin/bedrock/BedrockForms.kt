package dev.femtowns.plugin.bedrock

import dev.femtowns.plugin.menus.Screen
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

/**
 * Bedrock forms (Cumulus) through Floodgate, or through Geyser when Floodgate can't. Floodgate is required, but it can
 * still fail to start, and Geyser is often only on the proxy. So this class never names one of their classes: those live
 * in [FloodgateBridge], [GeyserBridge] and [Forms], which are only touched when the plugin is enabled.
 */
class BedrockForms(private val plugin: Plugin, private val enabled: () -> Boolean) {
    /** What /femtowns shows. */
    sealed interface Status {
        data class Works(val plugins: String) : Status
        data class Broken(val problem: String) : Status
        data object TurnedOff : Status
        data object NotInstalled : Status
    }

    private val warned = ConcurrentHashMap.newKeySet<String>()

    private val floodgate get() = plugin.server.pluginManager.isPluginEnabled("floodgate")
    private val geyser get() = plugin.server.pluginManager.isPluginEnabled("Geyser-Spigot")

    /** Tries every bridge that's installed, so a broken one shows up before a player runs into it. */
    fun status(): Status {
        if (!enabled()) return Status.TurnedOff
        if (!floodgate && !geyser) return Status.NotInstalled
        val works = ArrayList<String>()
        val broken = ArrayList<String>()
        fun probe(name: String, plugin: String, check: () -> Unit) {
            val version = this.plugin.server.pluginManager.getPlugin(plugin)?.pluginMeta?.version
            try {
                check()
                Forms.check()
                works += "$name $version"
            } catch (e: Throwable) {
                broken += "$name $version: ${e.javaClass.simpleName} ${e.message.orEmpty()}".trim()
            }
        }
        if (floodgate) probe("Floodgate", "floodgate") { FloodgateBridge.isBedrock(NOBODY) }
        if (geyser) probe("Geyser", "Geyser-Spigot") { GeyserBridge.isBedrock(NOBODY) }
        return if (broken.isEmpty()) Status.Works(works.joinToString(", ")) else Status.Broken(broken.joinToString("; "))
    }

    /**
     * Sends [screen] as a form. False means there's no form on their screen (they're on Java, or it couldn't be sent)
     * and they need the normal menu. [answer] is called on Geyser's thread.
     */
    fun show(player: Player, screen: Screen, answer: (() -> Unit) -> Unit): Boolean {
        if (!enabled()) return false
        val id = player.uniqueId
        val onFloodgate = floodgate && attempt("ask Floodgate who's on Bedrock") { FloodgateBridge.isBedrock(id) }
        val onGeyser = geyser && attempt("ask Geyser who's on Bedrock") { GeyserBridge.isBedrock(id) }
        if (!onFloodgate && !onGeyser) return false
        if (onFloodgate && attempt("send a form through Floodgate") { FloodgateBridge.send(id, Forms.build(screen, answer)) }) return true
        if (onGeyser && attempt("send a form through Geyser") { GeyserBridge.send(id, Forms.build(screen, answer)) }) return true
        warn("no form", "A Bedrock player got a chest menu, because the form couldn't be sent.", null)
        return false
    }

    /** Throwable, because a Floodgate or Geyser that doesn't fit throws linkage errors. */
    private fun attempt(what: String, body: () -> Boolean): Boolean = try {
        body()
    } catch (e: Throwable) {
        warn(what, "Couldn't $what. Bedrock players may get chest menus.", e)
        false
    }

    /** Every problem once, so a full server doesn't fill the console. */
    private fun warn(key: String, message: String, error: Throwable?) {
        if (warned.add(key)) plugin.logger.log(Level.WARNING, message, error)
    }

    private companion object {
        val NOBODY = UUID(0, 0)
    }
}
