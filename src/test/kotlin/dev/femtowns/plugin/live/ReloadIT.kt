package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/** `/plugman reload FemTowns`, the way staff update it. Works without Lands. Paper only. */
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
        server = server(NEW)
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

    /** The code has to be new too, not only the version it says. Needs `test-server/old/femtowns-0.12.0.jar`, see the workflow. */
    @Test
    fun `a reload runs the new version`() {
        assumeTrue(System.getProperty("live.platform") == "paper", "PlugManX isn't used on Folia")
        val old = Path.of("").toAbsolutePath().resolveSibling("test-server/old/femtowns-0.12.0.jar")
        assumeTrue(Files.isRegularFile(old), "No 0.12.0 jar")
        val version = Regex("femtowns-(.+)\\.jar").matchEntire(NEW.fileName.toString())!!.groupValues[1]
        server = server(old)
        server.use {
            server.start()
            FakePlayerClient("Staff", port = server.port).use { staff ->
                staff.connectAndAwaitSpawn()
                run("lp user Staff permission set femtowns.admin true", 2000)
                staff.says("femtowns", "FemTowns 0.12.0")
                // Only 0.12.1 and later can tell this without Lands.
                val chat = staff.chatCount()
                staff.sendCommand("femtowns landtest block 0 -61 0")
                Thread.sleep(2000)
                assertEquals(emptyList(), staff.chatSince(chat).filter { "is minecraft:" in it }, "That isn't the old version")

                server.swapPluginJar(NEW.fileName.toString(), NEW)
                reload()
                staff.says("femtowns", "FemTowns $version")
                staff.says("femtowns", "Database: works")
                staff.says("femtowns landtest block 0 -61 0", "block 0 -61 0 is minecraft:")
                println("PASS 0.12.0 became $version with PlugManX")
            }
            server.stopAndAssertClean()
        }
    }

    private fun server(jar: Path) = LiveServerHarness("paper", System.getProperty("live.mcVersion"), Path.of("").toAbsolutePath(), jar, null, downloadLuckPerms = true, withPlugMan = true)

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

    private companion object {
        val NEW: Path = Path.of(System.getProperty("femtowns.jar"))
    }
}
