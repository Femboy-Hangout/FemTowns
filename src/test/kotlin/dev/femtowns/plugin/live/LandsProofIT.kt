package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Milestone 0: the ten Lands checks with ordinary fake players (no op, no permissions). Every check runs and is
 * reported, so one failure doesn't hide the others.
 */
class LandsProofIT {
    private val results = mutableListOf<String>()
    private lateinit var server: LiveServerHarness

    private fun check(name: String, body: () -> Unit) {
        val line = try {
            body()
            "PASS  $name"
        } catch (e: Throwable) {
            "FAIL  $name: ${e.message?.lineSequence()?.take(3)?.joinToString(" ")?.take(600)}"
        }
        results += line
        println(line)
    }

    private fun console(command: String, reply: String): String {
        val from = server.readLog().length
        server.sendConsoleCommand(command)
        val log = server.awaitLog(Regex(reply), Duration.ofSeconds(20), from)
        return log.substring(from).lines().first { Regex(reply).containsMatchIn(it) }
    }

    private fun block(x: Int, y: Int, z: Int, type: String): Boolean =
        console("femtowns landtest block $x $y $z", "block $x $y $z is ").trim().endsWith(" is $type")

    private fun run(command: String, waitMs: Long = 300) {
        server.sendConsoleCommand(command)
        Thread.sleep(waitMs)
    }

    private fun put(player: String, x: Int, z: Int) = run("execute in minecraft:overworld run tp $player $x.5 $FLOOR $z.5", 1500)

    private fun status(player: String) = console("femtowns landtest status $player", "status $player:")

    private fun counts(player: String) = Regex("owned=\\d+ trusted=\\d+ claimed=\\d+").find(status(player))?.value ?: "none"

    @Test
    fun `lands protects a town without using slots`() {
        val root = Path.of("").toAbsolutePath()
        val given = System.getProperty("lands.jar").orEmpty()
        val lands = if (given.isNotBlank()) Path.of(given) else root.resolveSibling("test-server/paper/plugins").let { dir ->
            if (!Files.isDirectory(dir)) null
            else Files.list(dir).use { files -> files.filter { it.fileName.toString().matches(Regex("Lands-.*\\.jar")) }.findFirst().orElse(null) }
        }
        assumeTrue(lands != null && Files.isRegularFile(lands), "No Lands jar")
        server = LiveServerHarness(
            System.getProperty("live.platform"), System.getProperty("live.mcVersion"), root,
            Path.of(System.getProperty("femtowns.jar")), lands!!,
        )
        println("Testing with ${lands.fileName} on ${server.platform} ${server.mcVersion}")
        server.use {
            server.start()
            FakePlayerClient("Founder", port = server.port).use { founder ->
                FakePlayerClient("Friend", port = server.port).use { friend ->
                    FakePlayerClient("Stranger", port = server.port).use { stranger ->
                        listOf(founder, friend, stranger).forEach { it.connectAndAwaitSpawn() }
                        run("lp group default permission set lands.command.* true", 3000)
                        scenario(founder, friend, stranger)
                        check("the game knows the staff commands") { staffCommands() }
                        check("land around a camp can't be claimed") { campLand() }
                    }
                }
            }
            server.stopAndAssertClean()
        }
        println("\n==== RESULTS (${lands.fileName}, ${server.platform} ${server.mcVersion}) ====\n" + results.joinToString("\n"))
        if (results.any { it.startsWith("FAIL") }) fail(results.filter { it.startsWith("FAIL") }.joinToString("\n"))
    }

    /** The permission is given while they're online, like staff do it. Without the full list, the game marks commands red. */
    private fun staffCommands() = FakePlayerClient("Staff", port = server.port).use { staff ->
        staff.connectAndAwaitSpawn()
        Thread.sleep(1000)
        assertEquals(null, staff.commandWords("femtowns"))
        run("lp user Staff permission set femtowns.admin true", 3000)
        assertEquals(setOf("reload", "testmenu", "testsmith", "landtest", "buildtest", "menu", "camps", "info", "tp", "findcamp", "spawncamp", "removecamp",
            "list", "allow", "transfer", "rename", "helper", "remove", "repair", "setstage", "wait", "skipdays"), staff.commandWords("femtowns"))
        assertEquals(setOf("create", "status", "delete", "block"), staff.commandWords("femtowns", "landtest"))
        val chat = staff.chatCount()
        staff.sendCommand("femtowns")
        staff.awaitChatContaining("Database: works", chat)
        val screens = staff.openedScreenCount()
        staff.sendCommand("femtowns testmenu")
        staff.awaitScreenTitleContaining("Test menu", screens)
        Unit
    }

    /** By a player who owns nothing yet, or Lands refuses it because it isn't next to their own land. */
    private fun campLand() = FakePlayerClient("Staff", port = server.port).use { staff ->
        FakePlayerClient("Settler", port = server.port).use { settler ->
            staff.connectAndAwaitSpawn(); settler.connectAndAwaitSpawn()
            run("lp user Staff permission set femtowns.admin true", 2000)
            put("Staff", 3000, 3000)
            Thread.sleep(3000)
            var chat = staff.chatCount()
            staff.sendCommand("femtowns spawncamp")
            staff.awaitChatContaining("is here now", chat)
            chat = staff.chatCount()
            staff.sendCommand("femtowns camps")
            staff.awaitChatContaining("#1 at", chat)
            val (x, z) = Regex("#1 at (-?[0-9]+), (-?[0-9]+)").find(staff.chatSince(chat).joinToString())!!.destructured
            // Creating a land claims 3 x 3 chunks. One chunk from the camp, so all of them are in the 5 x 5 it needs.
            put("Settler", x.toInt() + 16, z.toInt())
            chat = settler.chatCount()
            settler.sendCommand("lands create SettlerBase")
            settler.awaitChatContaining("this land can't be claimed", chat)
            Thread.sleep(3000)
            require("claimed=0" in counts("Settler")) { counts("Settler") }
            assertEquals(1, settler.chatSince(chat).count { "this land can't be claimed" in it }, "${settler.chatSince(chat)}")
            // Further away it still works.
            put("Settler", 3150, 3000)
            settler.sendCommand("lands create SettlerHome")
            Thread.sleep(4000)
            require("owned=1" in counts("Settler")) { "${counts("Settler")} ${settler.chatSince(chat)}" }
        }
    }

    private fun scenario(founder: FakePlayerClient, friend: FakePlayerClient, stranger: FakePlayerClient) {
        for (name in listOf("Founder", "Friend", "Stranger")) run("effect give $name minecraft:resistance infinite 4 true")

        // Both own a normal land first.
        put("Founder", 1000, 1000)
        founder.sendCommand("lands create FounderBase")
        put("Friend", -1000, -1000)
        friend.sendCommand("lands create FriendBase")
        Thread.sleep(4000)
        println("Founder chat: ${founder.chatSince(0).takeLast(6)}")
        println("Friend chat: ${friend.chatSince(0).takeLast(6)}")
        val before = counts("Founder")
        println("Before: $before")

        put("Founder", 8, 8)
        val created = runCatching { console("femtowns landtest create Founder", "\\[FemTowns] (created|create failed)") }.getOrElse { it.message.orEmpty().take(300) }
        println(created)
        Thread.sleep(1500)
        val after = counts("Founder")

        check("1 owns a land already, town still works") {
            require("owned=1" in before) { "setup: the founder owns no land ($before)" }
            require("created" in created && "chunks=25" in created) { created }
            require("owned=1" in after) { after }
        }
        check("2 counts don't change") { require(before == after) { "before $before, after $after" } }
        run("fill 0 $FLOOR 0 12 $FLOOR 12 minecraft:air")
        run("setblock 6 $FLOOR 6 minecraft:chest")
        // Lands hands out tools on the first join; holding one swallows clicks.
        for (name in listOf("Founder", "Friend", "Stranger")) run("clear $name")
        run("setblock 10 $FLOOR 6 minecraft:stone")
        run("setblock 10 $FLOOR 10 minecraft:coarse_dirt")
        check("5 founder opens chests and builds") {
            put("Founder", 8, 8)
            val screens = founder.openedScreenCount()
            founder.useItemOnBlock(6, FLOOR, 6)
            val screen = founder.awaitScreenTitleContaining("", screens, Duration.ofSeconds(5))
            founder.closeContainer(screen)
            run("effect give Founder minecraft:haste infinite 100 true")
            founder.breakBlock(10, FLOOR, 10, Duration.ofSeconds(2))
            Thread.sleep(500)
            require(block(10, FLOOR, 10, "minecraft:air")) { "the founder couldn't break a block" }
        }
        check("6a stranger can't open chests, break or place") {
            put("Stranger", 8, 8)
            val screens = stranger.openedScreenCount()
            stranger.useItemOnBlock(6, FLOOR, 6)
            Thread.sleep(1500)
            require(stranger.openedScreenCount() == screens) { "a chest opened" }
            // Not plain dirt: grass grows over it, and that looks like a broken block.
            run("setblock 10 $FLOOR 10 minecraft:coarse_dirt")
            run("effect give Stranger minecraft:haste infinite 100 true")
            stranger.breakBlock(10, FLOOR, 10, Duration.ofSeconds(2))
            Thread.sleep(500)
            require(block(10, FLOOR, 10, "minecraft:coarse_dirt")) { "a block broke" }
            run("item replace entity Stranger weapon.mainhand with minecraft:tnt")
            stranger.useItemOnBlock(10, FLOOR - 1, 8)
            Thread.sleep(500)
            require(block(10, FLOOR, 8, "minecraft:air")) { "a block was placed" }
        }
        check("6b stranger can't hurt villagers") {
            val seen = stranger.spawnedEntityCount()
            run("execute in minecraft:overworld run summon minecraft:villager 9.5 $FLOOR 9.5 {NoAI:1b}", 1000)
            val villager = stranger.awaitSpawnedEntity("VILLAGER", seen)
            run("item replace entity Stranger weapon.mainhand with minecraft:netherite_sword", 1000)
            val health = stranger.entityHealthCount()
            stranger.attack(villager.id)
            Thread.sleep(1500)
            val hurt = runCatching { stranger.awaitEntityHealth(villager.id, health, Duration.ofSeconds(1)) { it < 20f } }.isSuccess
            require(!hurt) { "the villager was hurt" }
        }
        check("6c TNT does no damage") {
            fun blocks() = listOf(6, 10).map { z -> console("femtowns landtest block 10 $FLOOR $z", "block 10 $FLOOR $z is ").substringAfter(" is ").trim() }
            val before = blocks()
            require(before == listOf("minecraft:stone", "minecraft:coarse_dirt")) { "wrong before the TNT: $before" }
            run("execute in minecraft:overworld run summon minecraft:tnt 10.5 $FLOOR 7.5 {fuse:20}", 3500)
            val after = blocks()
            require(before == after) { "TNT broke blocks: $before is now $after" }
        }
        // The town reaches x = 47, so 48 is the first chunk outside.
        check("6d lava doesn't flow in from outside") {
            put("Stranger", 44, 8)
            run("fill 46 $FLOOR 6 50 $FLOOR 10 minecraft:air")
            run("setblock 48 $FLOOR 8 minecraft:lava", 9000)
            require(block(49, FLOOR, 8, "minecraft:lava")) { "setup: the lava didn't flow at all" }
            require(!block(47, FLOOR, 8, "minecraft:lava")) { "lava flowed into the town" }
            run("fill 46 $FLOOR 6 52 $FLOOR 12 minecraft:air")
        }
        check("6e a piston can't push in from outside") {
            run("setblock 49 $FLOOR 8 minecraft:piston[facing=west]")
            run("setblock 48 $FLOOR 8 minecraft:gold_block")
            run("setblock 50 $FLOOR 8 minecraft:redstone_block", 1500)
            require(!block(47, FLOOR, 8, "minecraft:gold_block")) { "a block was pushed into the town" }
            run("fill 46 $FLOOR 6 52 $FLOOR 12 minecraft:air")
        }

        check("9 founder can't change the town in Lands") {
            put("Founder", 8, 8)
            for (command in listOf("lands unclaim", "lands trust Stranger Founder_Town", "lands rename Stolen_Town", "lands delete Founder_Town", "lands confirm")) {
                founder.sendCommand(command)
                Thread.sleep(1200)
            }
            val now = status("Founder")
            require("land=Founder_Town" in now && "chunks=25" in now && "trusted=1" in now.substringAfter("|")) { now }
        }
        println("Founder after check 9: ${status("Founder")}")

        check("8 upkeep is zero and expiry leaves it alone") {
            val now = status("Founder")
            require("upkeep=0.0" in now) { now }
            val from = server.readLog().length
            for (command in listOf("lands admin expiration list", "lands admin expiration run", "lands admin expiration run confirm")) run(command, 4000)
            println("Expiry log: ${server.readLog().substring(from).take(1500)}")
            require("land=Founder_Town" in status("Founder")) { status("Founder") }
        }

        check("7 access is back after a restart") {
            founder.close(); friend.close(); stranger.close()
            Thread.sleep(1000)
            server.restart()
            FakePlayerClient("Founder", port = server.port).use { again ->
                val from = server.readLog().length
                again.connectAndAwaitSpawn()
                val start = System.nanoTime()
                server.awaitLog(Regex("access given to Founder"), Duration.ofSeconds(30), from)
                println("Access back ${(System.nanoTime() - start) / 1_000_000} ms after spawning")
                put("Founder", 8, 8)
                val screens = again.openedScreenCount()
                again.useItemOnBlock(6, FLOOR, 6)
                again.awaitScreenTitleContaining("", screens, Duration.ofSeconds(5))
            }
        }
        FakePlayerClient("Founder", port = server.port).use { again ->
            again.connectAndAwaitSpawn()
            Thread.sleep(3000)
            FakePlayerClient("Friend", port = server.port).use { friendAgain ->
                friendAgain.connectAndAwaitSpawn()
                Thread.sleep(3000)
                trustChecks(friendAgain)
            }
            check("10 deleting frees every chunk") {
                val line = console("femtowns landtest delete Founder", "\\[FemTowns] (deleted|delete failed)")
                require("deleted=true, chunks still claimed: 0" in line) { line }
                require(counts("Founder").startsWith("owned=1")) { counts("Founder") }
            }
        }
    }

    /** Lands never lets someone own a land and be trusted in another, so these players own nothing. */
    private fun trustChecks(host: FakePlayerClient) {
        fun trust(member: FakePlayerClient) {
            val from = member.chatCount()
            put(host.username, -1000, -1000)
            host.sendCommand("lands trust ${member.username}")
            Thread.sleep(2000)
            member.sendCommand("lands invites accept FriendBase")
            Thread.sleep(2500)
            println("${member.username} chat: ${member.chatSince(from)}; host: ${host.chatSince(0).takeLast(3)}")
        }

        fun town(member: FakePlayerClient, x: Int): String {
            put(member.username, x, 2000)
            val line = console("femtowns landtest create ${member.username}", "FemTowns. (created|create failed)")
            Thread.sleep(1500)
            return line
        }
        FakePlayerClient("Member", port = server.port).use { member ->
            member.connectAndAwaitSpawn()
            Thread.sleep(2500)
            check("3 already trusted in a friend's land, then gets a town") {
                trust(member)
                val had = counts("Member")
                require("owned=0 trusted=1" in had) { "setup: not trusted ($had)" }
                val line = town(member, 2000)
                require("chunks=25" in line) { line }
                require(counts("Member") == had) { "before $had, after ${counts("Member")}" }
            }
        }
        FakePlayerClient("Newbie", port = server.port).use { newbie ->
            newbie.connectAndAwaitSpawn()
            Thread.sleep(2500)
            check("4 has a town, then gets trusted by a friend") {
                val line = town(newbie, 3000)
                require("chunks=25" in line) { line }
                trust(newbie)
                require("owned=0 trusted=1" in counts("Newbie")) { counts("Newbie") }
            }
        }
    }

    private companion object {
        /** The first free layer of a default flat world. */
        const val FLOOR = -60
    }
}
