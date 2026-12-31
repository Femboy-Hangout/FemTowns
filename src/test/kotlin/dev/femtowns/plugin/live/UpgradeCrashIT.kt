package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertTrue

/** Kills the server while someone pays to grow, and while the houses go up. The town always gets what was paid for. */
class UpgradeCrashIT {
    private val s by lazy { TownScenes() }

    private fun crash(step: String, camp: TownScenes.Place, name: String) {
        val founder = s.join("Founder")
        // Lands puts its own items in the first slots of someone new.
        Thread.sleep(4000)
        s.buy(founder, camp, name)
        s.run("clear Founder"); s.run("eco set Founder 5000"); s.run("give Founder oak_log 256"); s.run("give Founder cobblestone 128", 1000)
        var page = s.press(founder, s.town(founder, name), 11, "Grow to a Homestead")
        page = s.press(founder, page, 13, "Grow to a Homestead")
        s.press(founder, page, 14, "Grow to a Homestead")
        Thread.sleep(2000)
        val sure = s.press(founder, s.press(founder, s.town(founder, name), 11, "Grow to a Homestead"), 15, "Start building?")
        val from = s.server.readLog().length
        founder.clickContainerSlot(sure, TownScenes.YES)
        if (step == "building") {
            s.server.awaitLog(Regex("$name of Founder is growing"), Duration.ofSeconds(30), from)
            Thread.sleep(6000)
            assertTrue("The buildings of $name are finished" !in s.server.readLog(), "Too late to crash")
        } else s.server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(30), from)
        s.server.crash()
        runCatching { founder.close() }
    }

    private fun after(step: String, camp: TownScenes.Place, name: String) {
        s.server.startAgain()
        val founder = s.join("Founder")
        try {
            s.server.awaitLog(Regex("The buildings of $name are finished"), Duration.ofSeconds(180))
            val money = s.balance(founder)
            println("Killed at '$step': balance=$money")
            assertTrue(money == 2500 || step != "building" && money == 5000, "$step: $money")
            val from = s.server.readLog().length
            s.server.sendConsoleCommand("femtowns buildtest ${camp.number} plains")
            val log = s.server.awaitLog(Regex("buildtest ${camp.number} (done|failed)"), Duration.ofSeconds(90), from).substring(from)
            assertTrue("problems=0 " in log, log.lines().filter { "buildtest" in it }.joinToString("\n"))
            s.console("femtowns remove $name confirm", "is a traveller camp again")
            Thread.sleep(1500)
        } finally { founder.close() }
        Thread.sleep(500)
    }

    @Test
    fun `a crash never leaves half a Homestead`() {
        s.server.use { server ->
            s.start()
            val camps = s.join("Staff").use { staff -> s.makeStaff("Staff"); s.run("gamerule mob_griefing false"); (0..2).map { s.camp(staff, 520 + it * 256, 520) } }
            // Or the crash forgets what they got a reward for, and they get those 25 twice.
            s.join("Founder").use { Thread.sleep(1500) }
            server.javaOptions = listOf("-Dfemtowns.pause-at=grow-paying")
            server.restart()
            crash("grow-paying", camps[0], "Elm"); server.javaOptions = listOf("-Dfemtowns.pause-at=grow-paid"); after("grow-paying", camps[0], "Elm")
            crash("grow-paid", camps[1], "Oak"); server.javaOptions = emptyList(); after("grow-paid", camps[1], "Oak")
            crash("building", camps[2], "Ash"); after("building", camps[2], "Ash")
            server.stopAndAssertClean()
        }
    }
}
