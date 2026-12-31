package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Kills the server at every step of buying and giving up a town. Nobody may lose money without getting the town. */
class TownCrashIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place

    private fun waitAt(step: String) { s.server.javaOptions = listOf("-Dfemtowns.pause-at=$step") }

    private fun hasTown() = "no towns" !in s.console("femtowns list", "Towns:|There are no towns")

    /** Says yes, and pulls the plug once FemTowns waits at [step]. */
    private fun crashWhileBuying(step: String) {
        val founder = s.join("Founder")
        // Lands puts its own items in the first slots of someone new, over the bread.
        Thread.sleep(4000)
        s.rich("Founder")
        s.console("femtowns allow Founder", "without waiting")
        val sure = s.untilSure(founder, s.talkToLeader(founder, camp, "Traveller camp"), "Elm")
        // So the economy has written the balance down, and only the payment itself is new.
        Thread.sleep(2000)
        val from = s.server.readLog().length
        founder.clickContainerSlot(sure, TownScenes.YES)
        s.server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(20), from)
        s.server.crash()
        runCatching { founder.close() }
    }

    /** Back after the crash. Gives the balance, and checks that a town is really protected and a camp can really be sold. */
    private fun after(step: String, town: Boolean, keep: Boolean = false) {
        s.server.startAgain()
        val founder = s.join("Founder")
        try {
            Thread.sleep(4000)
            val money = s.balance(founder)
            println("Killed at '$step': town=${hasTown()}, balance=$money")
            assertEquals(town, hasTown(), step)
            assertTrue(money == 1000 || town && money == 500, "$step: $money")
            if (town) {
                s.console("femtowns info Elm", "protected by Lands")
                assertTrue("Couldn't let" !in s.server.readLog(), "The founder can't get in")
                assertTrue("owned=0 trusted=0 claimed=0" in s.console("femtowns landtest status Founder", "status Founder:"), "It uses the founder's own slots")
                // Really opening something, not only Lands saying they may. Far from the fire, where only Lands decides.
                // They go there first, or that place isn't loaded yet.
                s.put("Founder", camp.x + 24, camp.z + 2)
                s.setBlock(camp.x + 24, TownScenes.FLOOR, camp.z, "chest")
                // Lands gives everyone new its selection tool, and a click with that opens nothing.
                s.run("clear Founder", 1000)
                val screens = founder.openedScreenCount()
                founder.useItemOnBlock(camp.x + 24, TownScenes.FLOOR, camp.z)
                founder.awaitScreenTitleContaining("", screens)
                if (!keep) s.console("femtowns remove Elm confirm", "is a traveller camp again")
            }
            assertTrue("owned=0 trusted=0 claimed=0" in s.console("femtowns landtest status Founder", "status Founder:"))
            Thread.sleep(1500)
        } finally { founder.close() }
        Thread.sleep(500)
    }

    @Test
    fun `a crash never costs money for nothing`() {
        s.server.use { server ->
            waitAt("claiming")
            s.start()
            s.join("Staff").use { staff -> s.makeStaff("Staff"); camp = s.camp(staff, 520, 520) }
            // Or the crash forgets what they got a reward for, and they get those 25 twice.
            s.join("Founder").use { Thread.sleep(1500) }
            // The camp itself has to be in the saved world, or the first crash takes it along.
            server.restart()
            crashWhileBuying("claiming"); waitAt("land"); after("claiming", town = false)
            crashWhileBuying("land"); waitAt("paying"); after("land", town = false)
            crashWhileBuying("paying"); waitAt("paid"); after("paying", town = true)
            crashWhileBuying("paid"); waitAt("leaving"); after("paid", town = true, keep = true)
            // Giving it up: the land may still be there after the crash.
            s.run("eco set Founder 1000", 2000)
            val from = server.readLog().length
            s.run("femtowns remove Elm confirm")
            server.awaitLog(Regex("Waiting at 'leaving'"), Duration.ofSeconds(20), from)
            server.crash()
            waitAt("nothing"); after("leaving", town = false)
            // And the camp can be sold again after all that.
            val founder = s.join("Founder")
            s.rich("Founder")
            val chat = founder.chatCount()
            s.console("femtowns allow Founder", "without waiting")
            founder.clickContainerSlot(s.untilSure(founder, s.talkToLeader(founder, camp, "Traveller camp"), "Elm"), TownScenes.YES)
            s.heard(founder, chat, "Elm is yours now", 30)
            founder.close()
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
