package dev.femtowns.plugin

import dev.femtowns.plugin.bedrock.BedrockForms
import dev.femtowns.plugin.lands.LandTest
import dev.femtowns.plugin.lands.LandsTowns
import dev.femtowns.plugin.menus.ChestMenu
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.storage.Database
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.IOException
import java.util.logging.Level

class FemTownsPlugin : JavaPlugin() {
    enum class LandsState { WORKS, MISSING, DOESNT_FIT }

    /** A file staff have to fix. [problem] says where the mistake is. */
    class BrokenFile(val file: String, val problem: String) : Exception("$file: $problem")

    @Volatile
    var settings = Settings()
        private set

    val forms = BedrockForms(this) { settings.bedrockForms }
    val menus = Menus(this, forms)

    var landsState = LandsState.MISSING
        private set

    /** Null when Lands isn't working: then nothing can be claimed. */
    var landTest: LandTest? = null
        private set

    /** Null when it couldn't be opened: then nothing can be saved, so nothing can be claimed. */
    var database: Database? = null
        private set

    override fun onEnable() {
        try {
            reloadFiles()
        } catch (e: BrokenFile) {
            logger.severe("There's a mistake in ${e.file}, so FemTowns uses its default settings and texts until it's fixed: ${e.problem}")
        }
        database = openDatabase()
        landTest = connectLands()
        server.pluginManager.registerEvents(ChestMenu.Clicks, this)
        registerCommand("femtowns", "FemTowns staff commands", StaffCommand(this))
        // Geyser finishes starting after the plugins do, so ask once the server runs.
        server.globalRegionScheduler.run(this) { _ -> logBedrock() }
    }

    override fun onDisable() {
        // Without our click handling the icons of an open menu could be taken out. Folia only stops with the server.
        server.onlinePlayers.forEach { player ->
            runCatching { if (player.openInventory.topInventory.holder is ChestMenu) player.closeInventory() }
        }
        try {
            database?.close()
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "The database didn't close properly.", e)
        }
    }

    /** Reads both files before using either, so one with a mistake changes nothing. */
    fun reloadFiles() {
        val config = readFile(Settings.FILE)
        val texts = readFile(Messages.FILE)
        MissingKeys.check(this, Settings.FILE, config, fill = false)
        MissingKeys.check(this, Messages.FILE, texts, fill = false)
        settings = Settings.read(config, logger::warning)
        Messages.use(texts, logger::warning)
    }

    private fun readFile(name: String): YamlConfiguration {
        val file = File(dataFolder, name)
        if (!file.exists()) saveResource(name, false)
        try {
            return YamlConfiguration().apply { load(file) }
        } catch (e: InvalidConfigurationException) {
            throw BrokenFile(name, e.message.orEmpty())
        } catch (e: IOException) {
            throw BrokenFile(name, e.message.orEmpty())
        }
    }

    private fun openDatabase(): Database? = try {
        Database(dataFolder)
    } catch (e: Exception) {
        logger.log(Level.SEVERE, "Couldn't open the database, so no towns can be claimed.", e)
        null
    }

    private fun connectLands(): LandTest? {
        if (!server.pluginManager.isPluginEnabled("Lands")) {
            logger.severe("Lands isn't installed or didn't start, so no towns can be claimed.")
            return null
        }
        return try {
            LandTest(this, LandsTowns(this)).also {
                it.start()
                server.pluginManager.registerEvents(it, this)
                landsState = LandsState.WORKS
                logger.info("Using Lands ${server.pluginManager.getPlugin("Lands")?.pluginMeta?.version} for protection.")
            }
        } catch (e: LinkageError) {
            landsState = LandsState.DOESNT_FIT
            logger.log(Level.SEVERE, "This Lands version doesn't fit FemTowns, so no towns can be claimed.", e)
            null
        }
    }

    private fun logBedrock() = when (val status = forms.status()) {
        is BedrockForms.Status.Works -> logger.info("Bedrock forms are on (${status.plugins}).")
        is BedrockForms.Status.Broken -> logger.warning("Bedrock forms don't work, Bedrock players get chest menus: ${status.problem}")
        BedrockForms.Status.TurnedOff -> logger.info("Bedrock forms are turned off in ${Settings.FILE}.")
        BedrockForms.Status.NotInstalled -> logger.warning("Floodgate isn't running, so Bedrock players get chest menus.")
    }
}
