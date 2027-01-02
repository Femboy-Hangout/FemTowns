package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What goes wrong outside of FemTowns: saving fails, Lands loses its data, someone replaces the world, or the plugin is reloaded. */
class TroubleIT {
    private fun TownScenes.inventoryFull(name: String) { run("give $name cobbled_deepslate ${64 * 35}", 800) }

    @Test
    fun `saving fails right after paying`() {
        val s = TownScenes()
        s.server.use { server ->
            server.javaOptions = listOf("-Dfemtowns.fail-at=paid")
            s.start()
            val staff = s.join("Staff"); var founder = s.join("Founder")
            val camp: TownScenes.Place
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                camp = s.camp(staff, 520, 520)
                Thread.sleep(4000)
                s.rich("Founder", bread = 0)
                // Every slot is taken: 16 bread and 35 stacks.
                s.run("give Founder bread 16", 300); s.inventoryFull("Founder")
                s.console("femtowns allow Founder", "without waiting")
                val sure = s.untilSure(founder, s.talkToLeader(founder, camp, "Traveller camp"), "Elm")
                val chat = founder.chatCount()
                val from = server.readLog().length
                founder.clickContainerSlot(sure, TownScenes.YES)
                // The bread is paid now. Something else takes its place before it comes back.
                server.awaitLog(Regex("Failing at 'paid'"), Duration.ofSeconds(30), from)
                s.run("give Founder cobbled_deepslate 64", 800)
                s.heard(founder, chat, "nothing was paid", 30)
                Thread.sleep(1500)
                assertEquals(1000, s.balance(founder), "The money isn't back")
                assertEquals(64 * 36, founder.countItems(), "There was room after all")
                val bread = s.ask(staff, "execute at Founder if entity @e[type=item,distance=..4,nbt={Item:{id:\"minecraft:bread\",count:16}}]", "execute.conditional")
                assertTrue("pass" in bread, "The bread isn't on the ground: $bread")
                s.run("clear Founder cobbled_deepslate", 3000)
                assertEquals(16, founder.countItems(), "They can't pick the bread up")
                s.console("femtowns list", "no towns")
            } finally { listOf(staff, founder).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)

            // The same with growing: the money comes back, and the materials stay handed in.
            server.javaOptions = listOf("-Dfemtowns.fail-at=grow-paid")
            // Not restart(): that wants a log without errors, and this one has the error we asked for.
            server.close()
            server.startAgain()
            founder = s.join("Founder")
            try {
                Thread.sleep(3000)
                s.buy(founder, camp, "Elm")
                val sure = s.untilSureToGrow(founder, "Elm")
                val chat = founder.chatCount()
                founder.clickContainerSlot(sure, TownScenes.YES)
                s.heard(founder, chat, "That didn't work", 30)
                Thread.sleep(1000)
                assertEquals(5000, s.balance(founder))
                s.press(founder, s.press(founder, s.town(founder, "Elm"), 11, "Grow to a Homestead"), 15, "Start building?")
                println("PASS saving failed twice and nothing was lost")
            } finally { founder.close() }
        }
    }

    /** The database breaks for longer, so it can't be saved that it's off either. Then there's no refund, or they'd have both after a restart. */
    @Test
    fun `nobody gets a refund and what they paid for`() {
        val s = TownScenes()
        s.server.use { server ->
            server.javaOptions = listOf("-Dfemtowns.fail-at=paid,grow-paid,purse-paid,call-off")
            s.start()
            val camp = s.join("Staff").use { staff -> s.makeStaff("Staff"); s.camp(staff, 520, 520) }
            // Not restart(): that wants a log without errors, and these have the ones we asked for.
            fun again() { Thread.sleep(1000); server.close(); server.startAgain() }
            s.join("Founder").use { founder ->
                Thread.sleep(4000)
                s.rich("Founder")
                s.console("femtowns allow Founder", "without waiting")
                val sure = s.untilSure(founder, s.talkToLeader(founder, camp, "Traveller camp"), "Elm")
                val chat = founder.chatCount()
                founder.clickContainerSlot(sure, TownScenes.YES)
                s.heard(founder, chat, "couldn't be saved yet", 40)
                assertEquals(500, s.balance(founder), "Refunded, and the next start gives them the town too")
            }
            again()
            s.console("femtowns info Elm", "Stage: 1 ")
            s.join("Founder").use { founder ->
                Thread.sleep(3000)
                assertEquals(500, s.balance(founder))
                val sure = s.untilSureToGrow(founder, "Elm")
                val chat = founder.chatCount()
                founder.clickContainerSlot(sure, TownScenes.YES)
                s.heard(founder, chat, "couldn't be saved yet", 60)
                assertEquals(2500, s.balance(founder), "Refunded, and the town still grows at the next start")
            }
            again()
            server.awaitLog(Regex("The buildings of Elm are finished"), Duration.ofSeconds(180))
            s.console("femtowns info Elm", "Stage: 2 ")
            s.join("Founder").use { founder ->
                Thread.sleep(3000)
                val chat = founder.chatCount()
                founder.clickContainerSlot(s.press(founder, s.town(founder, "Elm"), "The town's purse", "purse"), 12)
                s.heard(founder, chat, "couldn't be saved yet", 40)
                assertEquals(2350, s.balance(founder), "Refunded, and it's in the purse at the next start")
            }
            again()
            assertTrue("In the purse: 150" in s.console("femtowns info Elm", "Upkeep:"))
            println("PASS nobody got both")
        }
    }

    @Test
    fun `Lands and the world lose everything`() {
        val s = TownScenes()
        s.server.use { server ->
            s.start()
            val camp = s.join("Staff").use { staff -> s.makeStaff("Staff"); s.camp(staff, 520, 520) }
            s.join("Founder").use { founder -> Thread.sleep(3000); s.buy(founder, camp, "Elm"); s.grow(founder, "Elm") }
            Thread.sleep(1500)
            server.stopAndAssertClean()
            // Lands' own save is gone, like after someone deleted it or a backup was put back.
            server.serverDir.resolve("plugins/Lands/Data").toFile().deleteRecursively()
            server.startAgain()
            s.join("Founder").use { founder ->
                server.awaitLog(Regex("The land of the town Elm was gone, so it's made again"), Duration.ofSeconds(40))
                Thread.sleep(3000)
                s.console("femtowns info Elm", "protected by Lands")
                s.setBlock(camp.x + 20, TownScenes.FLOOR, camp.z + 20, "dirt")
                s.run("effect give Founder minecraft:haste infinite 100 true")
                s.put("Founder", camp.x + 20, camp.z + 18)
                founder.breakBlock(camp.x + 20, TownScenes.FLOOR, camp.z + 20)
                Thread.sleep(500)
                assertEquals("minecraft:air", s.block(camp.x + 20, TownScenes.FLOOR, camp.z + 20), "They can't build in their yard anymore")
                println("PASS Lands lost its data, and the town got its land back")
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()

            // A new world under the old name, like on a map wipe. Lands has to start empty too: it goes by the world's name, so an old
            // town's land would still be in the way there.
            server.serverDir.resolve("plugins/Lands/Data").toFile().deleteRecursively()
            val world = server.serverDir.resolve("world")
            assertTrue(Files.isDirectory(world))
            world.toFile().deleteRecursively()
            server.startAgain()
            s.console("femtowns list", "no towns")
            s.join("Founder").use { founder ->
                s.join("Staff").use { staff ->
                    // They can start over, and the houses of the old world don't count.
                    val again = s.camp(staff, 520, 520)
                    s.buy(founder, again, "Elm")
                    assertEquals(500, s.balance(founder))
                    s.console("femtowns info Elm", "Stage: 1 ")
                }
            }
            println("PASS a new world starts empty")
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    @Test
    fun `reloading while a town grows`() {
        assumeTrue(System.getProperty("live.platform") == "paper", "PlugManX isn't used on Folia")
        val s = TownScenes(morePlugins = listOf("PlugManX"))
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder")
            try {
                s.makeStaff("Staff")
                val camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                val sure = s.untilSureToGrow(founder, "Elm")
                var from = server.readLog().length
                founder.clickContainerSlot(sure, TownScenes.YES)
                server.awaitLog(Regex("Elm of Founder is growing"), Duration.ofSeconds(30), from)
                Thread.sleep(3000)
                assertTrue("The buildings of Elm are finished" !in server.readLog().substring(from), "Too late to reload")
                from = server.readLog().length
                server.sendConsoleCommand("plugman reload FemTowns")
                server.awaitLog(Regex("The buildings of Elm are finished"), Duration.ofSeconds(180), from)
                assertEquals(2500, s.balance(founder))
                from = server.readLog().length
                server.sendConsoleCommand("femtowns buildtest ${camp.number} plains")
                val log = server.awaitLog(Regex("buildtest ${camp.number} (done|failed)"), Duration.ofSeconds(90), from).substring(from)
                assertTrue("problems=0 " in log, log.lines().filter { "buildtest" in it }.joinToString("\n"))
                // The new copy protects it and lets the founder build, without joining again.
                s.run("effect give Founder minecraft:haste infinite 100 true")
                for ((dx, wanted) in listOf(20 to "minecraft:air", 15 to "minecraft:dirt")) {
                    s.setBlock(camp.x + dx, TownScenes.FLOOR, camp.z + 20, "dirt")
                    s.put("Founder", camp.x + dx, camp.z + 18)
                    founder.breakBlock(camp.x + dx, TownScenes.FLOOR, camp.z + 20)
                    Thread.sleep(500)
                    assertEquals(wanted, s.block(camp.x + dx, TownScenes.FLOOR, camp.z + 20), "at $dx after the reload")
                }
                println("PASS reloaded while a town was growing")
            } finally { listOf(staff, founder).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
