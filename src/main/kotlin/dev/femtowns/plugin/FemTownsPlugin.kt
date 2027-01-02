package dev.femtowns.plugin

import dev.femtowns.plugin.bedrock.BedrockForms
import dev.femtowns.plugin.buildings.BuildRegistry
import dev.femtowns.plugin.buildings.BuildingTest
import dev.femtowns.plugin.buildings.Construction
import dev.femtowns.plugin.buildings.Post
import dev.femtowns.plugin.camps.CampFolk
import dev.femtowns.plugin.camps.CampGuard
import dev.femtowns.plugin.camps.CampRegistry
import dev.femtowns.plugin.camps.CampSpots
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
import dev.femtowns.plugin.residents.Goods
import dev.femtowns.plugin.residents.Innkeeper
import dev.femtowns.plugin.residents.Sales
import dev.femtowns.plugin.placeholders.TownsExpansion
import dev.femtowns.plugin.residents.Explorer
import dev.femtowns.plugin.residents.Selling
import dev.femtowns.plugin.residents.Smith
import dev.femtowns.plugin.residents.Stablehand
import dev.femtowns.plugin.residents.Tips
import dev.femtowns.plugin.residents.Trader
import dev.femtowns.plugin.storage.Database
import dev.femtowns.plugin.storage.Receipts
import dev.femtowns.plugin.towns.Claiming
import dev.femtowns.plugin.towns.Clearing
import dev.femtowns.plugin.towns.TownAccess
import dev.femtowns.plugin.towns.TownActions
import dev.femtowns.plugin.towns.TownCommand
import dev.femtowns.plugin.towns.TownMenu
import dev.femtowns.plugin.towns.TownRegistry
import dev.femtowns.plugin.towns.TownStaff
import dev.femtowns.plugin.towns.TownUpkeep
import dev.femtowns.plugin.towns.Upgrades
import dev.femtowns.plugin.towns.YardGuard
import dev.femtowns.plugin.workers.Parcels
import dev.femtowns.plugin.workers.Worker
import dev.femtowns.plugin.workers.WorkerRules
import dev.femtowns.plugin.workers.Workers
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.logging.Level

class FemTownsPlugin : JavaPlugin() {
    enum class LandsState { WORKS, MISSING, DOESNT_FIT }

    /** A file staff have to fix. [problem] says where the mistake is. */
    class BrokenFile(val file: String, val problem: String) : Exception("$file: $problem")

    @Volatile
    var settings = Settings()
        private set

    @Volatile
    var goods = Goods()
        private set

    @Volatile
    var workerRules = WorkerRules()
        private set

    val forms = BedrockForms(this) { settings.bedrockForms }
    val menus = Menus(this, forms)
    val money: Money = ServerMoney(this)
    val construction = Construction(this)
    val buildingTest = BuildingTest(this)
    val smith = Smith(menus, money, logger) { settings.smith.prices }

    var landsState = LandsState.MISSING
        private set

    /** Null when Lands isn't working: then nothing can be claimed. */
    var landTest: LandTest? = null
        private set

    /** Null when it couldn't be opened: then nothing can be saved, so nothing can be claimed. */
    var database: Database? = null
        private set

    /** Null without Lands. */
    var upkeep: TownUpkeep? = null
        private set
    var clearing: Clearing? = null
        private set

    private var stopPlaceholders: (() -> Unit)? = null
    private var camps: CampRegistry? = null
    private var folk: CampFolk? = null

    /** Null when the database doesn't work. */
    var towns: TownRegistry? = null
        private set

    /** Null when the database doesn't work. */
    var workers: Workers? = null
        private set

    /** What stands around each camp. Null when the database doesn't work. */
    var builds: BuildRegistry? = null
        private set
    var yards: YardGuard? = null
        private set

    /** Null without Lands, like [claiming]. */
    var upgrades: Upgrades? = null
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
        startPlaceholders()
        // Geyser finishes starting after the plugins do, so ask once the server runs.
        server.globalRegionScheduler.run(this) { _ -> logBedrock() }
    }

    /** In its own class, because without PlaceholderAPI that class can't load. */
    private fun startPlaceholders() {
        if (!server.pluginManager.isPluginEnabled("PlaceholderAPI")) return
        try {
            val expansion = TownsExpansion(this)
            if (expansion.register()) stopPlaceholders = { expansion.unregister() } else logger.warning("PlaceholderAPI didn't take our placeholders, so %femtowns_...% won't work.")
        } catch (e: LinkageError) {
            logger.log(Level.WARNING, "This PlaceholderAPI version doesn't fit FemTowns, so %femtowns_...% won't work.", e)
        }
    }

    override fun onDisable() {
        // Or the ones of the old jar stay after a reload.
        runCatching { stopPlaceholders?.invoke() }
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

    /** Reads all files before using either, so one with a mistake changes nothing. */
    fun reloadFiles() {
        val config = readFile(Settings.FILE)
        val texts = readFile(Messages.FILE)
        val trades = readFile(Goods.FILE)
        val work = readFile(WorkerRules.FILE)
        MissingKeys.check(this, Settings.FILE, config, fill = false)
        MissingKeys.check(this, Messages.FILE, texts, fill = false)
        settings = Settings.read(config, logger::warning)
        goods = Goods.read(trades, logger::warning)
        workerRules = WorkerRules.read(work, warn = logger::warning)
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
        builds = try {
            BuildRegistry(database ?: return null)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read what's built around the camps, so camps and towns aren't protected.", e)
            return null
        }
        val isTown = { camp: Int -> towns.atCamp(camp) != null }
        val menu = TownMenu(this, towns, camps, TownActions(this, towns))
        val sales = try {
            Sales(database ?: return null)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read what the traders sold, so camps and towns aren't protected.", e)
            return null
        }
        val receipts = Receipts(this)
        val parcels = try {
            Parcels(this, database ?: return null, receipts)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read what the workers still have to hand out, so camps and towns aren't protected.", e)
            return null
        }
        server.pluginManager.registerEvents(parcels, this)
        val selling = Selling(this, sales, money, receipts)
        val trader = Trader(towns, sales, selling, menus, money) { goods }.also { server.pluginManager.registerEvents(it, this) }
        val stablehand = Stablehand(this, towns, sales, selling, menus, money, { settings.stable }) { campStaff?.visit(it.camp) }.also { server.pluginManager.registerEvents(it, this) }
        // After a reload nobody joins.
        server.onlinePlayers.forEach { trader.check(it); stablehand.check(it); parcels.check(it) }
        val tips = try {
            Tips(database ?: return null)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Couldn't read where the explorers sent people, so camps and towns aren't protected.", e)
            return null
        }
        val explorer = Explorer(this, towns, camps, tips, menus, money) { settings.explorer }
        val innkeeper = Innkeeper(this, towns, menus, money) { settings.inn }.also { server.pluginManager.registerEvents(it, this) }
        this.towns = towns
        townStaff = TownStaff(this, towns, menu)
        townCommand = TownCommand(server, towns, menu)
        val working = { camp: Int -> towns.atCamp(camp)?.let { town -> (1..Worker.slots(town.stage)).map { town.workers[it]?.kind } }.orEmpty() }
        val folk = CampFolk(this, camps, isTown, working) { camp ->
            val town = towns.atCamp(camp)
            // The buildings stay when a town is given up, so someone has to look there too.
            if (town?.growing != null) null
            else builds?.of(camp)?.levels.orEmpty().let { levels -> Post.entries.mapNotNull { post -> levels[post.plot]?.let { level ->
                val works = town != null && town.stage >= post.plot.stage
                val mount = post.stall?.takeIf { works }?.let { stablehand.inStall(town!!.id, it) }
                Post.Place(post, level, isOpen = works && (post.stall == null || mount != null), mount)
            } } }
        }
        this.folk = folk
        val workers = Workers(this, towns, parcels, menus, { workerRules }) { campStaff?.visit(it.camp) }
        this.workers = workers
        val watcher = CampWatcher(this, camps, folk, isTown)
        if (watcher.structure == null) logger.severe("The camps didn't load, so new land won't have any. Restart the server: reloading the plugin isn't enough.")
        server.pluginManager.registerEvents(CampGuard(camps, folk, towns::atCamp, { player, camp ->
            // Not in the middle of the click, or the menu and the trade window get in each other's way.
            player.scheduler.run(this, { menu.leader(player, camp) }, null)
        }) { player, town, role ->
            val place = CampFolk.placeOf(role)
            val stall = Post.of(role)?.stall
            player.scheduler.run(this, { when {
                place != null -> workers.talk(player, town, place)
                role == CampFolk.TRADER -> trader.open(player, town.id)
                stall != null -> stablehand.ask(player, town.id, stall)
                role == Post.GUARD.role -> player.sendMessage(Messages.text("guard.says", "town" to town.name))
                role == Post.EXPLORER.role -> explorer.open(player, town.id)
                role == Post.STABLEHAND.role -> stablehand.open(player, town.id)
                role == Post.SMITH.role -> smith.open(player, if (town.stage >= 4) settings.smith.marketTownDiscount else 0) { towns.get(town.id)?.isPaused == false }
                else -> innkeeper.open(player, town.id)
            } }, null)
        }, this)
        // After the camp's own guard, and before anyone gets to build: that's given when Lands is ready.
        server.pluginManager.registerEvents(YardGuard(this, towns, builds).also { yards = it }, this)
        server.pluginManager.registerEvents(watcher, this)
        server.pluginManager.registerEvents(CampSpots(this, watcher.structure), this)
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
        val upgrades = Upgrades(this, towns, camps, builds ?: return, construction, money)
        this.upgrades = upgrades
        val upkeep = TownUpkeep(this, towns, money).also { this.upkeep = it }
        val clearing = Clearing(this, towns, camps, builds ?: return, construction).also { this.clearing = it }
        server.pluginManager.registerEvents(clearing, this)
        upkeep.recover()
        // Not before Lands knows its lands, or a town that's fine looks like it lost its land.
        lands.whenLoaded {
            claiming.recover(); access.start(); upgrades.recover()
            server.asyncScheduler.runAtFixedRate(this, { _ -> upkeep.check(); clearing.check() }, 5, 60, TimeUnit.SECONDS)
        }
    }

    private fun logBedrock() = when (val status = forms.status()) {
        is BedrockForms.Status.Works -> logger.info("Bedrock forms are on (${status.plugins}).")
        is BedrockForms.Status.Broken -> logger.warning("Bedrock forms don't work, Bedrock players get chest menus: ${status.problem}")
        BedrockForms.Status.TurnedOff -> logger.info("Bedrock forms are turned off in ${Settings.FILE}.")
        BedrockForms.Status.NotInstalled -> logger.warning("Floodgate isn't running, so Bedrock players get chest menus.")
    }
}
