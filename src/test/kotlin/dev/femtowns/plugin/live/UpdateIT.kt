package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A server with a town from 0.4.0 gets the new jar. Its texts, settings, database and lands stay as they were. Needs `test-server/old/femtowns-0.4.0.jar`. */
class UpdateIT {
    @Test
    fun `a town from the version before`() {
        val old = Path.of("").toAbsolutePath().resolveSibling("test-server/old/femtowns-0.4.0.jar")
        assumeTrue(Files.isRegularFile(old), "No old jar")
        val s = TownScenes(pluginJar = old)
        s.server.use { server ->
            s.start()
            val camp: TownScenes.Place
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper")
            try {
                s.makeStaff("Staff")
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                helper.clickContainerSlot(s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm"), 12)
                Thread.sleep(1500)
                s.console("femtowns info Elm", "Helpers: Helper")
            } finally { listOf(staff, founder, helper).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
            val texts = server.serverDir.resolve("plugins/FemTowns/messages.yml")
            val before = Files.readString(texts)
            assertTrue("grow:" !in before, "That jar isn't an old one")

            server.update(Path.of(System.getProperty("femtowns.jar")))
            server.startAgain()
            assertEquals(before, Files.readString(texts), "The server's own texts changed")
            assertTrue(Files.list(server.serverDir.resolve("plugins/FemTowns")).use { files -> files.anyMatch { it.fileName.toString().startsWith("database-before-version") } }, "No copy of the old database")
            s.console("femtowns info Elm", "Helpers: Helper")
            s.console("femtowns info Elm", "protected by Lands")
            val again = s.join("Founder")
            try {
                Thread.sleep(3000)
                s.grow(again, "Elm")
                assertEquals(2500, s.balance(again))
                s.run("effect give Founder minecraft:haste infinite 100 true")
                for ((dx, wanted) in listOf(20 to "minecraft:air", 15 to "minecraft:dirt")) {
                    s.setBlock(camp.x + dx, TownScenes.FLOOR, camp.z + 20, "dirt")
                    s.put("Founder", camp.x + dx, camp.z + 18)
                    again.breakBlock(camp.x + dx, TownScenes.FLOOR, camp.z + 20)
                    Thread.sleep(500)
                    assertEquals(wanted, s.block(camp.x + dx, TownScenes.FLOOR, camp.z + 20), "at $dx after the update")
                }
                // Nothing they see is the name of a text instead of the text.
                assertEquals(emptyList(), again.chatSince(0).filter { Regex("\\b(grow|yard|colour|admin)\\.[a-z-]+").containsMatchIn(it) })
                println("PASS a town from 0.4.0 updates and grows")
            } finally { again.close() }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
