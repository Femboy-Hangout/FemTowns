package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** What the live tests with towns share: a server with Lands and an economy, camps on flat land, and what players press to buy one. */
class TownScenes(normalWorld: Boolean = false, morePlugins: List<String> = emptyList(), pluginJar: Path = Path.of(System.getProperty("femtowns.jar")), needsLands: Boolean = true) {
    val server: LiveServerHarness

    /** Where people stand next to the fire. Only a normal world has another one. */
    var floor = FLOOR

    init {
        val root = Path.of("").toAbsolutePath()
        val folder = root.resolveSibling("test-server")
        fun jar(where: String, name: String): Path? = folder.resolve(where).takeIf(Files::isDirectory)?.let { dir ->
            Files.list(dir).use { files -> files.filter { it.fileName.toString().matches(Regex("(?i)$name-.*\\.jar")) }.findFirst().orElse(null) }
        }
        val lands = System.getProperty("lands.jar").orEmpty().takeIf(String::isNotBlank)?.let(Path::of) ?: jar("paper/plugins", "Lands")
        val jars = listOfNotNull(jar("extra-plugins", "VaultUnlocked"), jar("extra-plugins", "FemEconomy"), jar("paper/plugins", "LuckPerms-Bukkit"))
        val more = morePlugins.mapNotNull { jar("paper/plugins", it) }
        assumeTrue(more.size == morePlugins.size, "Not all of $morePlugins")
        val complete = lands != null && jars.size == 3
        assumeTrue(complete || !needsLands, "No Lands, VaultUnlocked, FemEconomy and LuckPerms")
        // Nobody can buy a town without Lands, but camps and buildings work. So those tests also run on GitHub, where Lands can't be.
        server = LiveServerHarness(
            System.getProperty("live.platform"), System.getProperty("live.mcVersion"), root, pluginJar, lands.takeIf { complete }, if (complete) jars + more else more,
            normalWorld, freshWorld = !normalWorld, downloadLuckPerms = !complete,
        )
    }

    /** FemEconomy 1.0-013 forgets every balance of the session in which it made its database, so that one ends before anything happens. */
    fun start() {
        server.start()
        // These tests buy as many towns as they like. DailyLimitIT sets its own.
        val config = server.serverDir.resolve("plugins/FemTowns/config.yml")
        Files.writeString(config, Files.readString(config).replace("new-per-day: 3", "new-per-day: 0"))
        server.restart()
    }

    fun run(command: String, waitMs: Long = 300) { server.sendConsoleCommand(command); Thread.sleep(waitMs) }

    /** The console's answer. */
    fun console(command: String, reply: String): String {
        val from = server.readLog().length
        server.sendConsoleCommand(command)
        val log = server.awaitLog(Regex(reply), Duration.ofSeconds(20), from)
        return log.substring(from).lines().first { Regex(reply).containsMatchIn(it) }
    }

    fun join(name: String) = FakePlayerClient(name, port = server.port).also {
        it.connectAndAwaitSpawn()
        run("effect give $name minecraft:resistance infinite 4 true")
        // FemEconomy pays 25 for this one, in the middle of whatever is being counted.
        run("advancement grant $name only minecraft:story/mine_stone")
    }

    fun makeStaff(name: String) {
        run("lp user $name permission set femtowns.admin true", 1500)
    }

    fun put(name: String, x: Int, z: Int, wait: Long = 1500) = run("execute in minecraft:overworld run tp $name $x.5 $floor $z.5", wait)

    /** [x] and [z] are its campfire. */
    class Place(val number: Int, val x: Int, val z: Int)

    /** Puts a camp near there. The game turns it at random, so the fire can be a few blocks away. */
    fun camp(staff: FakePlayerClient, x: Int, z: Int): Place {
        put(staff.username, x, z, 3000)
        val chat = staff.chatCount()
        staff.sendCommand("femtowns spawncamp anyway")
        staff.awaitChatContaining("is here now", chat)
        val number = Regex("Camp (\\d+) is here now").find(staff.chatSince(chat).first { "is here now" in it })!!.groupValues[1].toInt()
        // Its villagers are looked for every ten seconds.
        Thread.sleep(3000)
        val (fireX, fireZ) = Regex("#$number at (-?\\d+), (-?\\d+)").find(ask(staff, "femtowns camps", "#$number at"))!!.destructured
        return Place(number, fireX.toInt(), fireZ.toInt())
    }

    fun ask(player: FakePlayerClient, command: String, answer: String): String {
        Thread.sleep(600)
        val since = player.chatCount()
        player.sendCommand(command)
        return heard(player, since, answer)
    }

    fun heard(player: FakePlayerClient, since: Int, answer: String, seconds: Int = 15): String {
        val deadline = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < deadline) {
            player.chatSince(since).firstOrNull { Regex(answer).containsMatchIn(it) }?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("${player.username}: no '$answer', only ${player.chatSince(since)}")
    }

    fun balance(player: FakePlayerClient): Int =
        Regex("Balance: \\D*([\\d,]+)").find(ask(player, "balance", "Balance: "))!!.groupValues[1].replace(",", "").toInt()

    fun rich(name: String, money: Int = 1000, bread: Int = 20) {
        run("clear $name", 200)
        run("eco set $name $money", 200)
        if (bread > 0) run("give $name bread $bread", 500)
    }

    /** Presses something, and gives back the next menu. */
    fun press(player: FakePlayerClient, menu: OpenedScreen, slot: Int, next: String): OpenedScreen {
        val since = player.openedScreenCount()
        player.clickContainerSlot(menu, slot)
        return player.awaitScreenTitleContaining(next, since)
    }

    /** The same, by what the button says. */
    fun press(player: FakePlayerClient, menu: OpenedScreen, label: String, next: String) = press(player, menu, player.slotOf(menu, label), next)

    /** Stands at the fire and talks to everyone until the menu with this title opens. The trader and innkeeper of a town have one too. [tap] does it like Bedrock often does. */
    fun talkToLeader(player: FakePlayerClient, camp: Place, title: String, tap: Boolean = false): OpenedScreen {
        val before = player.spawnedEntityCount()
        put(player.username, camp.x + 300, camp.z, 2500)
        // Next to the fire, not in it.
        put(player.username, camp.x + 1, camp.z + 1, 3500)
        val since = player.openedScreenCount()
        for (villager in player.spawnedEntitiesSince(before).filter { it.type == "VILLAGER" }.distinctBy { it.id }) {
            if (tap) player.attack(villager.id) else player.interact(villager.id)
            Thread.sleep(700)
            if (player.openedScreensSince(since).any { title in it.title }) return player.awaitScreenTitleContaining(title, since)
        }
        throw AssertionError("${player.username} found no leader at ${camp.x} ${camp.z}: ${player.spawnedEntitiesSince(before)} ${player.chatSince(0).takeLast(5)}")
    }

    /** From the leader's menu to the last question. */
    fun untilSure(player: FakePlayerClient, offer: OpenedScreen, name: String): OpenedScreen {
        val slots = player.slotUpdateCount()
        val check = press(player, offer, BUY, "Buy this camp")
        val dialogs = player.dialogCount()
        player.clickContainerSlot(check, BUY)
        val window = runCatching { player.awaitDialog(dialogs) }.getOrElse { problem ->
            // Two buttons instead of three: something is missing.
            val page = player.slotUpdatesSince(slots).filter { it.containerId == check.id && it.item != null }.associate { it.slot to "${it.item!!.amount} of item ${it.item.id}" }
                .filterKeys { it in 9..17 || it > 26 }
            throw AssertionError("No name window for ${player.username}. The page before it: $page. Balance ${runCatching { balance(player) }}. Chat: ${player.chatSince(0).takeLast(5)}", problem)
        }
        val since = player.openedScreenCount()
        player.pressDialogButton(window, "yes", mapOf("text" to name))
        return player.awaitScreenTitleContaining("Buy this camp?", since)
    }

    /** Buys a camp for someone who has nothing yet. */
    fun buy(player: FakePlayerClient, camp: Place, name: String, money: Int = 1000) {
        // Lands puts its own items in the first slots of someone new, over the bread.
        Thread.sleep(4000)
        rich(player.username, money)
        console("femtowns allow ${player.username}", "without waiting")
        val sure = untilSure(player, talkToLeader(player, camp, "Traveller camp"), name)
        val chat = player.chatCount()
        player.clickContainerSlot(sure, YES)
        heard(player, chat, "$name is yours now", 30)
    }

    /** Up to the last question, with everything handed in. */
    fun untilSureToGrow(player: FakePlayerClient, name: String, money: Int = 5000, to: String = "Homestead"): OpenedScreen {
        val title = "Grow to a $to"
        val needs = when (to) {
            "Homestead" -> listOf("oak_log 256" to "Logs", "cobblestone 128" to "Cobblestone")
            "Township" -> listOf("oak_log 512" to "Logs", "stone_bricks 256" to "Stone bricks", "iron_ingot 64" to "Iron ingots")
            else -> listOf("stone_bricks 512" to "Stone bricks", "iron_ingot 128" to "Iron ingots", "diamond 32" to "Diamonds")
        }
        run("clear ${player.username}"); run("eco set ${player.username} $money")
        for ((item) in needs) run("give ${player.username} $item", 700)
        var page = press(player, town(player, name), title, title)
        for ((_, button) in needs) page = press(player, page, button, title)
        Thread.sleep(1500)
        return press(player, press(player, town(player, name), title, title), "Start building", "Start building?")
    }

    fun grow(player: FakePlayerClient, name: String, money: Int = 5000, to: String = "Homestead") {
        val sure = untilSureToGrow(player, name, money, to)
        val chat = player.chatCount()
        player.clickContainerSlot(sure, YES)
        heard(player, chat, "$name is a $to now", 240)
    }

    /** Checks every block of the town's buildings. The last line says how many problems there are. */
    fun checkBuildings(camp: Place): String {
        val from = server.readLog().length
        server.sendConsoleCommand("femtowns buildtest ${camp.number} plains")
        val log = server.awaitLog(Regex("buildtest ${camp.number} (done|failed)"), Duration.ofSeconds(120), from).substring(from).lines().filter { "buildtest ${camp.number}" in it }
        println(log.joinToString("\n") { "PASS? " + it.substringAfter("buildtest ") })
        return log.last()
    }

    fun town(player: FakePlayerClient, name: String): OpenedScreen {
        Thread.sleep(600)
        val since = player.openedScreenCount()
        player.sendCommand("town")
        return player.awaitScreenTitleContaining(name, since)
    }

    /** What the console sees there: `minecraft:stone`. */
    fun block(x: Int, y: Int, z: Int): String = console("femtowns landtest block $x $y $z", "block $x $y $z").trim().substringAfterLast(' ').substringAfterLast('=')

    /** Whether there's a lantern post [dx], [dz] from the fire. */
    fun hasPost(camp: Place, dx: Int, dz: Int) =
        (0..2).map { block(camp.x + dx, floor + it, camp.z + dz) } == listOf("minecraft:oak_fence", "minecraft:oak_fence", "minecraft:lantern")

    fun setBlock(x: Int, y: Int, z: Int, block: String) = run("execute in minecraft:overworld run setblock $x $y $z minecraft:$block", 150)

    companion object {
        const val FLOOR = -60
        /** The third of three buttons. */
        const val BUY = 14
        const val YES = 11
        const val NO = 15
    }
}
