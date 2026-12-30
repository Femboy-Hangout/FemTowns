package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Milestone 1, on a server without Lands: starting, settings, who can use what, and every kind of menu on Java. */
class GroundworkIT {
    private val root = Path.of("").toAbsolutePath()
    private lateinit var server: LiveServerHarness

    private fun server(otherPlugins: List<Path> = emptyList()) = LiveServerHarness(
        System.getProperty("live.platform"), System.getProperty("live.mcVersion"), root,
        Path.of(System.getProperty("femtowns.jar")), null, otherPlugins,
    )

    /** Sends a console command and returns the log from there up to [reply]. */
    private fun console(command: String, reply: String): String {
        val from = server.readLog().length
        server.sendConsoleCommand(command)
        return server.awaitLog(Regex(reply), Duration.ofSeconds(20), from).substring(from)
    }

    private fun setting(name: String) = server.serverDir.resolve("plugins/FemTowns").resolve(name)

    private fun edit(file: String, from: String, to: String) {
        val text = Files.readString(setting(file))
        assertTrue(from in text, "'$from' isn't in $file")
        Files.writeString(setting(file), text.replace(from, to))
    }

    @Test
    fun `works without Lands`() {
        server = server()
        server.use {
            server.start()
            assertTrue("Lands isn't installed or didn't start, so no towns can be claimed." in server.readLog())
            checkStatus()
            checkReload()
            FakePlayerClient("Staff", port = server.port).use { staff ->
                FakePlayerClient("Visitor", port = server.port).use { visitor ->
                    staff.connectAndAwaitSpawn()
                    visitor.connectAndAwaitSpawn()
                    checkOnlyStaff(visitor)
                    checkQuestion(staff)
                    checkNothingCanBeTaken(staff)
                    checkTyping(staff)
                    checkSmithWithoutMoney(staff)
                    checkLeaving(staff)
                }
            }
            server.restart()
            checkStatus()
            server.stopAndAssertClean()
        }
    }

    /**
     * With Geyser on the same server too. [checkStatus] covers Floodgate alone, like behind a proxy.
     * No Bedrock player joins, so this doesn't replace trying it by hand.
     */
    @Test
    fun `finds Floodgate and Geyser`() {
        val folder = root.resolveSibling("test-server/extra-plugins")
        val jars = if (!Files.isDirectory(folder)) emptyList() else Files.list(folder).use { files ->
            files.filter { it.fileName.toString().matches(Regex("(?i)geyser-spigot.*\\.jar")) }.toList()
        }
        assumeTrue(jars.size == 1, "Geyser isn't in the test server's extra-plugins")
        server = server(jars)
        server.use {
            server.start()
            val log = server.awaitLog(Regex("\\[FemTowns] .*Bedrock forms"), Duration.ofSeconds(60))
            assertTrue(Regex("Bedrock forms are on \\(Floodgate .+, Geyser .+\\)").containsMatchIn(log), log.lines().filter { "Bedrock" in it }.joinToString("\n"))
            server.stopAndAssertClean()
        }
    }

    private fun checkStatus() {
        val status = console("femtowns", "/femtowns menu, camps")
        assertTrue("Lands: not installed" in status, status)
        assertTrue("Bedrock: forms are on (Floodgate" in status, status)
        assertTrue("Database: works" in status, status)
        assertTrue("Money: no VaultUnlocked" in status, status)
        assertTrue("Camps: 0 known" in status, status)
        console("femtowns landtest status", "That needs Lands")
        console("femtowns testmenu", "Only players can open a menu")
    }

    private fun checkReload() {
        console("femtowns reload", "Settings and texts reloaded")
        edit("messages.yml", "Settings and texts reloaded.", "All fresh.")
        console("femtowns reload", "All fresh")

        // A mistake in one file: neither is used, so the changed text from the other one doesn't show up.
        edit("messages.yml", "All fresh.", "Not yet.")
        val config = Files.readString(setting("config.yml"))
        Files.writeString(setting("config.yml"), "camps: [oops\n")
        console("femtowns reload", "There's a mistake in config.yml, so nothing changed")
        assertEquals("camps: [oops\n", Files.readString(setting("config.yml")), "FemTowns must never rewrite a config")
        Files.writeString(setting("config.yml"), config.replace("helpers: 3", "helpers: -4"))
        val log = console("femtowns reload", "Not yet\\.")
        assertTrue("'towns.helpers' has to be a whole number from 0 to 50" in log, log)
        Files.writeString(setting("config.yml"), config)
        edit("messages.yml", "Not yet.", "Settings and texts reloaded.")
        console("femtowns reload", "Settings and texts reloaded")
    }

    private fun checkOnlyStaff(visitor: FakePlayerClient) {
        assertEquals(null, visitor.commandWords("femtowns"), "Players shouldn't see staff commands while typing")
        val chat = visitor.chatCount()
        val screens = visitor.openedScreenCount()
        for (command in listOf("femtowns", "femtowns reload", "femtowns testmenu")) visitor.sendCommand(command)
        visitor.awaitChatContaining("nknown", chat)
        Thread.sleep(1500)
        assertEquals(emptyList(), visitor.chatSince(chat).filter { "FemTowns" in it || "Lands" in it })
        assertEquals(screens, visitor.openedScreenCount())
    }

    private fun openMenu(staff: FakePlayerClient): OpenedScreen {
        val since = staff.openedScreenCount()
        server.sendConsoleCommand("execute as Staff run femtowns testmenu")
        return staff.awaitScreenTitleContaining("Test menu", since)
    }

    private fun openQuestion(staff: FakePlayerClient): OpenedScreen {
        val menu = openMenu(staff)
        val since = staff.openedScreenCount()
        // A double click has to open it once.
        repeat(2) { staff.clickContainerSlot(menu, 12) }
        val question = staff.awaitScreenTitleContaining("Are you sure?", since)
        Thread.sleep(1000)
        assertEquals(1, staff.openedScreensSince(since).size)
        return question
    }

    private fun checkQuestion(staff: FakePlayerClient) {
        var chat = staff.chatCount()
        val yes = openQuestion(staff)
        repeat(2) { staff.clickContainerSlot(yes, 11) }
        staff.awaitChatContaining("You said yes.", chat)
        Thread.sleep(1000)
        assertEquals(1, staff.chatSince(chat).count { "You said" in it }, "${staff.chatSince(chat)}")

        chat = staff.chatCount()
        staff.closeContainer(openQuestion(staff))
        staff.awaitChatContaining("You said no, or closed it.", chat)

        chat = staff.chatCount()
        staff.clickContainerSlot(openQuestion(staff), 15)
        staff.awaitChatContaining("You said no, or closed it.", chat)
        Thread.sleep(500)
        assertEquals(1, staff.chatSince(chat).count { "You said" in it }, "${staff.chatSince(chat)}")
    }

    private fun checkNothingCanBeTaken(staff: FakePlayerClient) {
        val menu = openMenu(staff)
        val since = staff.slotUpdateCount()
        staff.clickContainerSlot(menu, 4)
        staff.shiftClickContainerSlot(menu, 4)
        staff.shiftClickContainerSlot(menu, 0)
        Thread.sleep(1000)
        staff.closeContainer(menu)
        Thread.sleep(1000)
        val taken = staff.slotUpdatesSince(since).filter { it.item != null && (it.containerId != menu.id || it.slot >= 27) }
        assertEquals(emptyList(), taken)
    }

    private fun openTyping(staff: FakePlayerClient): org.cloudburstmc.nbt.NbtMap {
        val menu = openMenu(staff)
        val since = staff.dialogCount()
        staff.clickContainerSlot(menu, 14)
        return staff.awaitDialog(since)
    }

    private fun checkTyping(staff: FakePlayerClient) {
        var chat = staff.chatCount()
        val window = openTyping(staff)
        repeat(2) { staff.pressDialogButton(window, "yes", mapOf("text" to " <red>Rose Hill ")) }
        staff.awaitChatContaining("You typed: <red>Rose Hill", chat)
        Thread.sleep(1000)
        assertEquals(1, staff.chatSince(chat).count { "You typed" in it })

        chat = staff.chatCount()
        staff.pressDialogButton(openTyping(staff), "no")
        staff.awaitChatContaining("You closed it without typing", chat)
    }

    private fun checkSmithWithoutMoney(staff: FakePlayerClient) {
        val chat = staff.chatCount()
        server.sendConsoleCommand("clear Staff")
        server.sendConsoleCommand("give Staff iron_sword[damage=100]")
        Thread.sleep(1500)
        server.sendConsoleCommand("execute as Staff run femtowns testsmith")
        staff.awaitChatContaining("Paying doesn't work right now", chat)
    }

    /** Leaving with a menu open mustn't cause errors; [LiveServerHarness.stopAndAssertClean] looks for them. */
    private fun checkLeaving(staff: FakePlayerClient) {
        openQuestion(staff)
        staff.close()
        Thread.sleep(1500)
    }
}
