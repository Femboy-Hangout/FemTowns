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
import dev.femtowns.plugin.towns.Claiming
import dev.femtowns.plugin.towns.TownAccess
import dev.femtowns.plugin.towns.TownActions
import dev.femtowns.plugin.towns.TownCommand
import dev.femtowns.plugin.towns.TownMenu
import dev.femtowns.plugin.towns.TownRegistry
import dev.femtowns.plugin.towns.TownStaff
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
    private var folk: CampFolk? = null

    /** Null when the database doesn't work. */
    var towns: TownRegistry? = null
        private set

    var townStaff: TownStaff? = null
        private set
    private var townCommand: TownCommand? = null

    /** Null without Lands: then there's no protection, so nothing can be claimed or given up. */
    var claiming: Claiming? = null
        private set
    var townAccess: TownAccess? = null
        private set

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
            townCommand?.let { town -> it.registrar().register(town.node(), "Your town") }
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
        val towns = try {
            TownRegistry(database ?: return null) { server.getWorld(it) != null }
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read the towns, so camps and towns aren't protected.", e)
            return null
        }
        val isTown = { camp: Int -> towns.atCamp(camp) != null }
        val menu = TownMenu(this, towns, camps, TownActions(this, towns))
        this.towns = towns
        townStaff = TownStaff(this, towns, menu)
        townCommand = TownCommand(server, towns, menu)
        val folk = CampFolk(this, camps, isTown)
        this.folk = folk
        val watcher = CampWatcher(this, camps, folk, isTown)
        if (watcher.structure == null) logger.severe("The camps didn't load, so new land won't have any. Restart the server: reloading the plugin isn't enough.")
        server.pluginManager.registerEvents(CampGuard(camps, folk, towns::atCamp) { player, camp ->
            // Not in the middle of the click, or the menu and the trade window get in each other's way.
            player.scheduler.run(this, { menu.leader(player, camp) }, null)
        }, this)
        server.pluginManager.registerEvents(watcher, this)
        watcher.start()
        this.camps = camps
        campStaff = CampStaff(this, camps, folk, watcher)
        return CampsCommand(camps, watcher, menus, isTown)
    }

    private fun connectLands(): LandTest? {
        if (!server.pluginManager.isPluginEnabled("Lands")) {
            logger.severe("Lands isn't installed or didn't start, so no towns can be claimed.")
            return null
        }
        return try {
            val lands = LandsTowns(this)
            LandTest(this, lands).also {
                it.start()
                server.pluginManager.registerEvents(it, this)
                startClaiming(lands)
                landsState = LandsState.WORKS
                logger.info("Using Lands ${server.pluginManager.getPlugin("Lands")?.pluginMeta?.version} for protection.")
            }
        } catch (e: LinkageError) {
            landsState = LandsState.DOESNT_FIT
            logger.log(Level.SEVERE, "This Lands version doesn't fit FemTowns, so no towns can be claimed.", e)
            null
        }
    }

    private fun startClaiming(lands: LandsTowns) {
        val camps = camps ?: return
        val towns = towns ?: return
        val claiming = Claiming(this, towns, camps, folk ?: return, lands, money)
        val access = TownAccess(this, towns, lands, claiming)
        server.pluginManager.registerEvents(CampClaims(camps, claiming::isWorkingOn), this)
        server.pluginManager.registerEvents(access, this)
        this.claiming = claiming
        townAccess = access
        // Not before Lands knows its lands, or a town that's fine looks like it lost its land.
        lands.whenLoaded { claiming.recover(); access.start() }
    }

    private fun logBedrock() = when (val status = forms.status()) {
        is BedrockForms.Status.Works -> logger.info("Bedrock forms are on (${status.plugins}).")
        is BedrockForms.Status.Broken -> logger.warning("Bedrock forms don't work, Bedrock players get chest menus: ${status.problem}")
        BedrockForms.Status.TurnedOff -> logger.info("Bedrock forms are turned off in ${Settings.FILE}.")
        BedrockForms.Status.NotInstalled -> logger.warning("Floodgate isn't running, so Bedrock players get chest menus.")
    }
}
