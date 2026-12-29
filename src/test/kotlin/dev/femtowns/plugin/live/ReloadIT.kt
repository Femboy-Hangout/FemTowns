package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/** `/plugman reload FemTowns`, the way staff update it. PlugManX and LuckPerms come from the test server. Paper only. */
class ReloadIT {
    private lateinit var server: LiveServerHarness

    private fun run(command: String, waitMs: Long = 500) { server.sendConsoleCommand(command); Thread.sleep(waitMs) }

    private fun FakePlayerClient.says(command: String, answer: String) {
        Thread.sleep(600)
        val chat = chatCount()
        sendCommand(command)
        awaitChatContaining(answer, chat)
    }

    private fun FakePlayerClient.villagers(): String {
        Thread.sleep(600)
        val chat = chatCount()
        sendCommand("execute if entity @e[type=villager,distance=..40]")
        awaitChatContaining("execute.conditional", chat)
        return chatSince(chat).last { "execute.conditional" in it }
    }

    @Test
    fun `everything still works after a reload`() {
        assumeTrue(System.getProperty("live.platform") == "paper", "PlugManX isn't used on Folia")
        val root = Path.of("").toAbsolutePath()
        val folder = root.resolveSibling("test-server/paper/plugins")
        val jars = if (!Files.isDirectory(folder)) emptyList() else Files.list(folder).use { files ->
            files.filter { it.fileName.toString().matches(Regex("(LuckPerms-Bukkit|PlugManX).*\\.jar")) }.toList()
        }
        assumeTrue(jars.size == 2, "No PlugManX and LuckPerms jars")
        server = LiveServerHarness("paper", System.getProperty("live.mcVersion"), root, Path.of(System.getProperty("femtowns.jar")), null, jars)
        server.use {
            server.start()
            FakePlayerClient("Staff", port = server.port).use { staff ->
                staff.connectAndAwaitSpawn()
                run("lp user Staff permission set minecraft.command.* true")
                run("lp user Staff permission set femtowns.admin true", 2000)
                run("gamemode creative Staff")
                run("execute in minecraft:overworld run tp Staff 0 -60 5000", 4000)
                staff.says("femtowns spawncamp", "Camp 1 is here now")
                Thread.sleep(12_000)
                assertEquals(true, "pass_count 3" in staff.villagers(), staff.villagers())

                reload()
                check(staff)
                // An update: the new jar has another name. And with a menu open.
                val screens = staff.openedScreenCount()
                staff.sendCommand("femtowns menu")
                staff.awaitScreenTitleContaining("Camps", screens)
                server.swapPluginJar("femtowns-new.jar")
                reload()
                check(staff)
            }
            server.stopAndAssertClean()
        }
    }

    private fun reload() {
        val from = server.readLog().length
        server.sendConsoleCommand("plugman reload FemTowns")
        server.awaitLog(Regex("FemTowns has been reloaded"), Duration.ofSeconds(30), from)
        // Players are looked at every two seconds, villagers every ten.
        Thread.sleep(13_000)
    }

    private fun check(staff: FakePlayerClient) {
        assertEquals(true, staff.commandWords("femtowns")?.contains("spawncamp"), "The game lost the commands")
        staff.says("femtowns", "Database: works")
        staff.says("femtowns camps", "#1 at")
        var screens = staff.openedScreenCount()
        staff.sendCommand("camps")
        staff.closeContainer(staff.awaitScreenTitleContaining("Camps", screens))
        screens = staff.openedScreenCount()
        staff.sendCommand("femtowns testmenu")
        staff.closeContainer(staff.awaitScreenTitleContaining("Test menu", screens))
        assertEquals(true, "pass_count 3" in staff.villagers(), "Doubles or missing: ${staff.villagers()}")
        // Saving works in the new copy, and it still knows what's protected.
        staff.says("femtowns removecamp 99", "no camp with number 99")
        staff.says("femtowns removecamp 1", "confirm")
    }
}
