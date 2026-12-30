package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Milestone 2: a camp the world made by itself, in a normal new world. Needs LuckPerms, which gives the staff permission. */
class CampsIT {
    private lateinit var server: LiveServerHarness

    private fun run(command: String, waitMs: Long = 500) { server.sendConsoleCommand(command); Thread.sleep(waitMs) }

    /** The answer to a vanilla command. Folia's console doesn't print those, so an op asks. */
    private fun FakePlayerClient.ask(command: String, answer: String): String {
        val since = chatCount()
        // Too many commands in a row and the server kicks for spam.
        Thread.sleep(600)
        sendCommand(command)
        val deadline = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < deadline) {
            chatSince(since).firstOrNull { Regex(answer).containsMatchIn(it) }?.let { return it }
            Thread.sleep(200)
        }
        throw AssertionError("/$command: no '$answer', only ${chatSince(since)}")
    }

    private fun FakePlayerClient.isBlock(x: Int, y: Int, z: Int, type: String) = "conditional.pass" in ask("execute if block $x $y $z $type", "execute.conditional")

    private fun FakePlayerClient.count(type: String): Int =
        Regex("pass_count (\\d+)").find(ask("execute if entity @e[type=$type,distance=..24]", "execute.conditional"))?.groupValues?.get(1)?.toInt() ?: 0

    @Test
    fun `a camp in new land`() {
        val root = Path.of("").toAbsolutePath()
        val folder = root.resolveSibling("test-server/paper/plugins")
        val luckPerms = if (!Files.isDirectory(folder)) null else Files.list(folder).use { files -> files.filter { it.fileName.toString().startsWith("LuckPerms-Bukkit") }.findFirst().orElse(null) }
        assumeTrue(luckPerms != null, "No LuckPerms jar")
        server = LiveServerHarness(
            System.getProperty("live.platform"), System.getProperty("live.mcVersion"), root, Path.of(System.getProperty("femtowns.jar")), null,
            listOf(luckPerms!!), normalWorld = true,
        )
        server.use {
            server.start()
            FakePlayerClient("Staff", port = server.port).use { staff ->
                FakePlayerClient("Visitor", port = server.port).use { visitor ->
                    staff.connectAndAwaitSpawn(); visitor.connectAndAwaitSpawn()
                    // Not op: LuckPerms 5.5.71 can't send its own commands to an op on 26.4.1, and then the whole list is missing.
                    run("lp user Staff permission set minecraft.command.* true"); run("lp user Staff permission set femtowns.admin true", 2000)
                    for (name in listOf("Staff", "Visitor")) run("effect give $name minecraft:resistance infinite 4 true")
                    scenario(staff, visitor)
                }
            }
            server.restart()
            FakePlayerClient("Staff", port = server.port).use { staff ->
                staff.connectAndAwaitSpawn()
                afterRestart(staff)
            }
            server.stopAndAssertClean()
        }
    }

    private var fire = Triple(0, 0, 0)
    private var number = 0

    private fun scenario(staff: FakePlayerClient, visitor: FakePlayerClient) {
        val place = staff.ask("locate structure femtowns:camp", "locate.structure")
        val (x, z) = (Regex("(-?\\d+) ~ (-?\\d+)").find(place) ?: throw AssertionError(place)).destructured
        println("Nearest camp: $x $z")
        // A visit first, only to make the land. Spectators never find a camp.
        run("gamemode spectator Staff")
        run("execute in minecraft:overworld run tp Staff $x 250 $z", 15_000)
        val line = staff.ask("femtowns camps", "#\\d+")
        println(line)
        number = Regex("#(\\d+)").find(line)!!.groupValues[1].toInt()

        val seen = visitor.chatCount()
        run("gamemode survival Staff", 100)

        val jump = staff.teleportCount()
        staff.sendCommand("femtowns tp $number")
        val at = staff.awaitTeleport("to the camp", jump, Duration.ofSeconds(30)) { it[1] < 200 }
        fire = Triple(Math.floor(at[0] - 2).toInt(), Math.floor(at[1]).toInt(), Math.floor(at[2] - 2).toInt())
        val (fx, fy, fz) = fire
        assertTrue(staff.isBlock(fx, fy, fz, "campfire"), "No campfire at $fire")
        assertTrue(staff.isBlock(fx, fy - 1, fz, "hay_block"))
        println("Camp $number at $fire")

        // Found: once, and everyone else hears it.
        visitor.awaitChatContaining("Staff found a traveller camp", seen)
        assertTrue("found" in staff.ask("femtowns info", "#$number"))

        // The villagers, and that the tents are really there.
        val leader = staff.awaitSpawnedEntity("VILLAGER", 0, Duration.ofSeconds(30))
        Thread.sleep(12_000)
        assertEquals(3, staff.count("villager"))
        assertTrue(staff.count("horse") <= 2)
        // The roof of the first tent, for each way the camp can be turned.
        val roof = listOf(-7 to -6, 6 to -7, 7 to 6, -6 to 7)
        assertTrue(roof.any { (dx, dz) -> staff.isBlock(fx + dx, fy + 3, fz + dz, "white_wool") }, "No tent")

        // Nobody can break it or hurt them. The visitor stands within reach of all three. A tap that arrives as a hit talks, once.
        var chat = visitor.chatCount()
        run("execute in minecraft:overworld positioned $fx $fy ${fz + 1} run tp Visitor ~ ~ ~", 3000)
        visitor.breakBlock(fx, fy, fz, Duration.ofSeconds(6))
        visitor.awaitChatContaining("belongs to the travellers", chat)
        assertTrue(staff.isBlock(fx, fy, fz, "campfire"))
        chat = visitor.chatCount()
        val health = visitor.damageHistory(leader.id)
        val shown = visitor.openedScreenCount()
        repeat(3) { visitor.attack(leader.id) }
        Thread.sleep(2000)
        // The leader opens a menu, the other two say something. Whichever this is, it answers once.
        val answers = visitor.openedScreensSince(shown).onEach(visitor::closeContainer).map { it.title } + visitor.chatSince(chat).filter { ":" in it && "travellers" !in it }
        assertEquals(1, answers.size, "$answers")
        assertEquals(health, visitor.damageHistory(leader.id))
        run("execute in minecraft:overworld positioned $fx ${fy + 1} $fz run summon minecraft:tnt ~2 ~ ~", 6000)
        assertTrue(staff.isBlock(fx, fy, fz, "campfire") && staff.isBlock(fx, fy - 1, fz, "hay_block"))
        assertEquals(3, staff.count("villager"))

        // The list, and muting.
        fun camps(): OpenedScreen {
            val since = visitor.openedScreenCount()
            visitor.sendCommand("camps")
            return visitor.awaitScreenTitleContaining("Camps", since)
        }
        chat = visitor.chatCount()
        visitor.clickContainerSlot(camps(), 13)
        visitor.awaitChatContaining("That camp is close by", chat)
        // The bell in the corner, and the menu comes back.
        val bell = camps()
        val again = visitor.openedScreenCount()
        visitor.clickContainerSlot(bell, 26)
        visitor.closeContainer(visitor.awaitScreenTitleContaining("Camps", again))
        visitor.ask("camps mute", "hear about newly found camps again")
        visitor.ask("camps mute", "won't hear")
        visitor.ask("camps mute", "hear")

        // The smell, from the west side.
        chat = visitor.chatCount()
        visitor.close()
        val menus = staff.openedScreenCount()
        staff.sendCommand("femtowns menu")
        val list = staff.awaitScreenTitleContaining("Camps", menus)
        // The only camp sits in the middle. Into it, to the question, "keep it", and back to the list.
        var since = staff.openedScreenCount()
        staff.clickContainerSlot(list, 13)
        val one = staff.awaitScreenTitleContaining("Camp $number", since)
        since = staff.openedScreenCount()
        staff.clickContainerSlot(one, 14)
        val question = staff.awaitScreenTitleContaining("Remove camp $number?", since)
        since = staff.openedScreenCount()
        staff.clickContainerSlot(question, 15)
        val kept = staff.awaitScreenTitleContaining("Camp $number", since)
        since = staff.openedScreenCount()
        staff.clickContainerSlot(kept, 18)
        staff.closeContainer(staff.awaitScreenTitleContaining("Camps", since))
        assertEquals(3, staff.count("villager"), "Keeping it changed something")
    }

    private fun afterRestart(staff: FakePlayerClient) {
        val (fx, fy, fz) = fire
        run("effect give Staff minecraft:resistance infinite 4 true")
        run("execute in minecraft:overworld run tp Staff ${fx + 2}.5 $fy ${fz + 2}.5", 14_000)
        assertEquals(3, staff.count("villager"), "After a restart")

        // Coming from 80 blocks away you smell it, but not once you've been there.
        FakePlayerClient("Newcomer", port = server.port).use { newcomer ->
            newcomer.connectAndAwaitSpawn()
            run("effect give Newcomer minecraft:resistance infinite 4 true")
            val chat = newcomer.chatCount()
            run("execute in minecraft:overworld run tp Newcomer ${fx - 80} 200 $fz", 100)
            newcomer.awaitChatContaining("smell a campfire to the east", chat)
        }

        // A second one, by hand.
        run("execute in minecraft:overworld run tp Staff ${fx + 400} 200 $fz", 8000)
        run("gamemode creative Staff")
        val chat = staff.chatCount()
        staff.sendCommand("femtowns spawncamp anyway")
        staff.awaitChatContaining("is here now", chat)
        println(staff.chatSince(chat))

        // Two new ones: not the same twice, and it takes you to the fire.
        val numbers = (1..2).map {
            val since = staff.chatCount()
            val jump = staff.teleportCount()
            staff.sendCommand("femtowns findcamp")
            staff.awaitChatContaining("only just made", since, timeout = Duration.ofSeconds(90))
            val at = staff.awaitTeleport("to a new camp", jump, Duration.ofSeconds(90)) { true }
            val near = Triple(Math.floor(at[0] - 2).toInt(), Math.floor(at[1]).toInt(), Math.floor(at[2] - 2).toInt())
            println("New camp at $near: ${staff.chatSince(since)}")
            assertTrue(staff.isBlock(near.first, near.second, near.third, "campfire"))
            near
        }
        assertEquals(2, numbers.toSet().size)

        // Removing asks first, sends them away and lifts the protection.
        run("execute in minecraft:overworld run tp Staff ${fx + 2}.5 $fy ${fz + 2}.5", 3000)
        staff.ask("femtowns removecamp $number", "confirm")
        assertEquals(3, staff.count("villager"))
        staff.ask("femtowns removecamp $number confirm", "removed")
        Thread.sleep(2000)
        assertEquals(0, staff.count("villager"))
        Thread.sleep(12_000)
        assertEquals(0, staff.count("villager"), "They came back")
        staff.ask("femtowns tp $number", "no camp")
    }
}
