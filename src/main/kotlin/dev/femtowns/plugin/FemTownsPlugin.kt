package dev.femtowns.plugin

import dev.femtowns.plugin.bedrock.BedrockForms
import dev.femtowns.plugin.camps.CampFolk
import dev.femtowns.plugin.camps.CampGuard
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.camps.CampStaff
import dev.femtowns.plugin.camps.CampWatcher
import dev.femtowns.plugin.camps.CampsCommand
import dev.femtowns.plugin.economy.Money
import dev.femtowns.plugin.economy.ServerMoney
import dev.femtowns.plugin.lands.CampClaims
import dev.femtowns.plugin.lands.LandTest
import dev.femtowns.plugin.lands.LandsTowns
import dev.femtowns.plugin.menus.ChestMenu
import dev.femtowns.plugin.menus.Menus
import dev.femtowns.plugin.residents.Smith
import dev.femtowns.plugin.storage.Database
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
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
    val money: Money = ServerMoney(this)
    val smith = Smith(menus, money, logger) { settings.smith.prices }

    var landsState = LandsState.MISSING
        private set

    /** Null when Lands isn't working: then nothing can be claimed. */
    var landTest: LandTest? = null
        private set

    /** Null when it couldn't be opened: then nothing can be saved, so nothing can be claimed. */
    var database: Database? = null
        private set

    private var camps: CampRegistry? = null

    /** Null when the database doesn't work: then camps aren't noted or protected. */
    var campStaff: CampStaff? = null
        private set

    override fun onEnable() {
        try {
            reloadFiles()
        } catch (e: BrokenFile) {
            logger.severe("There's a mistake in ${e.file}, so FemTowns uses its default settings and texts until it's fixed: ${e.problem}")
        }
        database = openDatabase()
        val campsCommand = startCamps()
        landTest = connectLands()
        server.pluginManager.registerEvents(ChestMenu.Clicks, this)
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) {
            it.registrar().register(StaffCommand(this).node(), "FemTowns staff commands")
            if (campsCommand != null) it.registrar().register(campsCommand.node(), "Traveller camps that have been found")
        }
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

    private fun startCamps(): CampsCommand? {
        val camps = try {
            CampRegistry(database ?: return null) { logger.log(Level.SEVERE, "Couldn't save something about a camp.", it) }
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read the camps, so they aren't protected.", e)
            return null
        }
        val folk = CampFolk(this, camps)
        val watcher = CampWatcher(this, camps, folk)
        if (watcher.structure == null) logger.severe("The camps didn't load, so new land won't have any. Restart the server: reloading the plugin isn't enough.")
        server.pluginManager.registerEvents(CampGuard(camps, folk), this)
        server.pluginManager.registerEvents(watcher, this)
        watcher.start()
        this.camps = camps
        campStaff = CampStaff(this, camps, folk, watcher)
        return CampsCommand(camps, watcher, menus)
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
                camps?.let { camps -> server.pluginManager.registerEvents(CampClaims(camps), this) }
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
