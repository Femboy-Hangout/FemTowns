package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A server with a town from 0.4.0 gets the new jar. Its texts, settings, database and lands stay as they were. Needs `test-server/old/femtowns-0.4.0.jar`. */
class UpdateIT {
    /** Needs `test-server/old/femtowns-0.12.0.jar`. */
    @Test
    fun `yards from before they had posts get them`() {
        val old = Path.of("").toAbsolutePath().resolveSibling("test-server/old/femtowns-0.12.0.jar")
        assumeTrue(Files.isRegularFile(old), "No 0.12.0 jar")
        val s = TownScenes(pluginJar = old)
        val floor = TownScenes.FLOOR
        s.server.use { server ->
            s.start()
            val camp: TownScenes.Place
            val staff = s.join("Staff"); val founder = s.join("Founder")
            try {
                s.makeStaff("Staff")
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                // Both yards get a hill.
                s.run("execute in minecraft:overworld run fill ${camp.x + 24} $floor ${camp.z + 24} ${camp.x + 28} ${floor + 3} ${camp.z + 28} minecraft:dirt")
                s.run("execute in minecraft:overworld run fill ${camp.x - 28} $floor ${camp.z - 28} ${camp.x - 22} ${floor + 3} ${camp.z - 22} minecraft:dirt")
                val from = server.readLog().length
                s.console("femtowns setstage Elm 3 confirm", "Elm")
                server.awaitLog(Regex("The buildings of Elm are finished"), java.time.Duration.ofSeconds(240), from)
                // They built in it already: a floor with a hut on one corner, and a hole in another.
                s.run("execute in minecraft:overworld run fill ${camp.x + 17} $floor ${camp.z + 17} ${camp.x + 20} ${floor + 3} ${camp.z + 20} minecraft:oak_log hollow")
                s.setBlock(camp.x - 32, floor - 1, camp.z - 32, "air")
            } finally { listOf(staff, founder).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()

            server.update(Path.of(System.getProperty("femtowns.jar")))
            server.startAgain()
            s.join("Founder").use {
                s.put("Founder", camp.x + 3, camp.z + 3, 8000)
                for ((dx, dz) in listOf(21 to 17, 32 to 17, 17 to 32, 32 to 32, -17 to -17, -32 to -17, -17 to -32, -31 to -32)) assertTrue(s.hasPost(camp, dx, dz), "No post at $dx $dz")
                assertEquals("minecraft:oak_log", s.block(camp.x + 17, floor + 3, camp.z + 17))
                assertEquals("minecraft:air", s.block(camp.x + 17, floor + 4, camp.z + 17), "A post on their roof")
                println("PASS yards from 0.12.0 get posts")
                // Repairing makes the yard nobody used flat, and leaves the one with the hut alone.
                val from = server.readLog().length
                s.console("femtowns repair Elm", "Elm")
                server.awaitLog(Regex("The buildings of Elm are finished"), java.time.Duration.ofSeconds(240), from)
                Thread.sleep(3000)
                assertTrue(s.block(camp.x - 25, floor, camp.z - 25) in listOf("minecraft:air", "minecraft:short_grass"), "The hill is still there")
                for ((dx, dz) in listOf(-17 to -17, -32 to -32)) assertTrue(s.hasPost(camp, dx, dz), "No post at $dx $dz after the repair")
                assertEquals("minecraft:oak_log", s.block(camp.x + 17, floor + 3, camp.z + 17), "Their hut is gone")
                assertEquals("minecraft:dirt", s.block(camp.x + 26, floor + 1, camp.z + 26), "The yard with the hut changed")
                println("PASS an old yard on a hill is made flat")
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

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
