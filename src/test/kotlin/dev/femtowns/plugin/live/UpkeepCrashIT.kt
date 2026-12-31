package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Kills the server while someone fills the purse and while a yard gets cleared, and lets saving go wrong right after paying. */
class UpkeepCrashIT {
    private val s by lazy { TownScenes() }

    private fun state() = s.console("femtowns info Elm", "Upkeep:").substringAfter("In the purse: ").trim()

    private fun put(founder: FakePlayerClient) = founder.clickContainerSlot(s.press(founder, s.town(founder, "Elm"), "The town's purse", "purse"), 12)

    @Test
    fun `a crash never loses what was paid`() {
        s.server.use { server ->
            s.start()
            val camp = s.join("Staff").use { staff -> s.makeStaff("Staff"); s.run("gamerule mob_griefing false"); s.camp(staff, 520, 520) }
            s.join("Founder").use { founder -> s.buy(founder, camp, "Elm"); s.grow(founder, "Elm"); s.run("eco set Founder 1000", 1000) }
            var inside = 0
            var money = 1000
            for (step in listOf("purse-paying", "purse-paid")) {
                server.javaOptions = listOf("-Dfemtowns.pause-at=$step")
                server.restart()
                val founder = s.join("Founder")
                Thread.sleep(3000)
                val from = server.readLog().length
                put(founder)
                server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(30), from)
                // FemEconomy saves on its own time.
                if (step == "purse-paid") Thread.sleep(3000)
                server.crash()
                runCatching { founder.close() }
                server.javaOptions = emptyList()
                server.startAgain()
                inside += 150
                assertEquals("$inside", state(), "After '$step'")
                s.join("Founder").use { back ->
                    Thread.sleep(2000)
                    val now = s.balance(back)
                    println("Killed at '$step': balance=$now")
                    assertTrue(now == money || step == "purse-paid" && now == money - 150, "$now")
                    money = now
                }
                Thread.sleep(500)
            }

            // Saving fails: the money comes back.
            server.javaOptions = listOf("-Dfemtowns.fail-at=purse-paid")
            server.restart()
            s.join("Founder").use { founder ->
                Thread.sleep(3000)
                val chat = founder.chatCount()
                put(founder)
                s.heard(founder, chat, "That didn't work", 30)
                Thread.sleep(1000)
                assertEquals(money, s.balance(founder), "The money isn't back")
                assertEquals("$inside", state())
            }
            Thread.sleep(500)

            // While the yard gets cleared. Not restart(): that log has the error we asked for.
            server.javaOptions = emptyList()
            server.close()
            server.startAgain()
            val (x, z) = camp.x + 17 to camp.z + 17
            s.join("Founder").use { founder ->
                Thread.sleep(3000)
                s.put("Founder", camp.x + 3, camp.z + 3, 3000)
                // Fifteen layers: at a hundred blocks a tick that's two seconds.
                s.run("execute in minecraft:overworld run fill $x -60 $z ${x + 15} -46 ${z + 15} minecraft:stone", 1000)
                val since = founder.openedScreenCount()
                founder.sendCommand("town abandon")
                val sure = s.press(founder, founder.awaitScreenTitleContaining("Give up Elm?", since), 14, "Give up Elm?")
                val chat = founder.chatCount()
                founder.clickContainerSlot(s.press(founder, sure, TownScenes.YES, "really sure"), TownScenes.YES)
                s.heard(founder, chat, "gets cleared in 3 days")
                val from = server.readLog().length
                server.sendConsoleCommand("femtowns skipdays camp ${camp.number} 3")
                server.awaitLog(Regex("as if 3 days"), Duration.ofSeconds(20), from)
                Thread.sleep(700)
                assertTrue("are cleared" !in server.readLog().substring(from), "Too late to crash")
                server.crash()
            }
            server.startAgain()
            server.awaitLog(Regex("yards of camp ${camp.number} are cleared"), Duration.ofSeconds(120))
            for (y in listOf(-60, -53, -46)) for (d in listOf(0, 8, 15)) assertEquals("minecraft:air", s.block(x + d, y, z + d), "at $d $y")
            assertEquals("minecraft:grass_block", s.block(x + 8, -61, z + 8))
            println("PASS a crash while clearing")
            server.stopAndAssertClean()
        }
    }
}
