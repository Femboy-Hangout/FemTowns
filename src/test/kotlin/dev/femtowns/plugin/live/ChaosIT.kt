package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Players who click everything at random and leave in the middle of it, and several towns that build at once. */
class ChaosIT {
    @Test
    fun `nothing gets lost with random clicks`() {
        val s = TownScenes()
        // The same clicks every time, so a mistake can be found again.
        val random = Random(20261230)
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); var founder = s.join("Founder"); var helper = s.join("Helper")
            try {
                s.makeStaff("Staff")
                val camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                val invite = s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm")
                helper.clickContainerSlot(invite, 12)
                Thread.sleep(1500)
                // FemEconomy pays for this one, and that's not our money.
                for (name in listOf("Founder", "Helper")) s.run("advancement grant $name everything", 1500)
                s.run("clear Founder"); s.run("clear Helper"); s.run("eco set Founder 5000")
                // Not enough for both to finish it: 200 of the 256 logs.
                s.run("give Founder oak_log 120"); s.run("give Founder cobblestone 100"); s.run("give Helper birch_log 80"); s.run("give Helper cobblestone 60", 1000)

                val end = System.currentTimeMillis() + 60_000
                var clicks = 0
                while (System.currentTimeMillis() < end) {
                    for (player in listOf(founder, helper)) {
                        if (random.nextInt(25) == 0) {
                            // Gone right after a click, and back again.
                            player.close()
                            Thread.sleep(700)
                            val back = s.join(player.username)
                            Thread.sleep(1200)
                            if (player === founder) founder = back else helper = back
                            continue
                        }
                        val screens = player.openedScreenCount()
                        if (random.nextInt(4) == 0) player.sendCommand("town")
                        Thread.sleep(150)
                        val screen = player.openedScreensSince(maxOf(0, screens - 1)).lastOrNull() ?: continue
                        // Not the last buttons of the first page: a new name, giving up, or not helping anymore. Those have tests of their own.
                        if ("Elm" in screen.title || "Helpers" in screen.title) player.clickContainerSlot(screen, if (player === founder) 11 else 12)
                        else player.clickContainerSlot(screen, 9 + random.nextInt(18))
                        clicks++
                    }
                }
                Thread.sleep(3000)
                val from = server.readLog().length
                s.console("femtowns info Elm", "protected by Lands")
                val given = Regex("Handed in for the next stage: (.*)").find(server.readLog().substring(from))!!.groupValues[1]
                fun given(what: String) = Regex("(\\d+) $what").find(given)?.groupValues?.get(1)?.toInt() ?: 0
                val carried = founder.countItems() + helper.countItems()
                println("PASS? $clicks random clicks: handed in '$given', carried $carried, balance ${s.balance(founder)}")
                assertEquals(120 + 100 + 80 + 60, given("logs") + given("cobblestone") + carried, "Something's lost or doubled")
                assertEquals(5000, s.balance(founder))
                assertTrue(given("logs") <= 200 && given("cobblestone") <= 128 && given("logs") + given("cobblestone") > 0)
            } finally { listOf(staff, founder, helper).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    /** Someone without rights, and someone who loses them while the menu is open. */
    @Test
    fun `no more than you're allowed`() {
        val s = TownScenes()
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                val camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                val before = s.console("femtowns info Elm", "Founder:")
                for (command in listOf("femtowns remove Elm confirm", "femtowns transfer Elm Rival confirm", "femtowns rename Elm Mine", "femtowns helper Elm add Rival",
                    "femtowns allow Rival", "femtowns removecamp ${camp.number} confirm", "femtowns buildtest ${camp.number} plains", "femtowns reload", "town rename Mine", "town helper add Rival")) {
                    rival.sendCommand(command)
                    Thread.sleep(700)
                }
                assertTrue("Founder" in before && "Founder" in s.console("femtowns info Elm", "Founder:"), "A stranger changed something")
                s.console("femtowns info Elm", "Helpers: -")
                s.console("femtowns info Elm", "Stage: 1 ")

                s.ask(founder, "town helper add Helper", "They have to accept first")
                helper.clickContainerSlot(s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm"), 12)
                Thread.sleep(1500)
                s.run("clear Helper"); s.run("give Helper oak_log 64", 800)
                val page = s.press(helper, s.town(helper, "Elm"), 12, "Grow to a Homestead")
                // Out of the town with that page still open.
                s.ask(founder, "town helper remove Helper", "isn't a helper anymore")
                helper.clickContainerSlot(page, 13)
                Thread.sleep(1500)
                assertEquals(64, helper.countItems(), "Someone who isn't a helper anymore could still hand in")
                s.console("femtowns info Elm", "Handed in for the next stage: -")
                println("PASS nobody does more than they're allowed")
            } finally { listOf(staff, founder, helper, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    /** Six Homesteads at the same time. Lag is time per tick: over 50 ms everyone feels it. */
    @Test
    fun `several towns build at once`() {
        val s = TownScenes()
        s.server.use { server ->
            server.start()
            s.join("Staff").use { staff ->
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                val camps = (0..5).map { s.camp(staff, 520 + it % 3 * 256, 520 + it / 3 * 256) }
                val from = server.readLog().length
                camps.forEach { server.sendConsoleCommand("femtowns buildtest ${it.number} plains") }
                Thread.sleep(6000)
                val measured = server.readLog().length
                if (server.platform == "paper") {
                    // Per 5, 10 and 60 seconds: average/least/most.
                    s.run("mspt", 1500)
                    val lines = server.readLog().substring(measured)
                    println("PASS? milliseconds per tick while six towns build: ${lines.trim().take(400)}")
                    val average = Regex("(\\d+(?:\\.\\d+)?)/\\d+(?:\\.\\d+)?/\\d+(?:\\.\\d+)?").find(lines)!!.groupValues[1].toDouble()
                    assertTrue(average < 40, "A tick takes $average ms, and over 50 everyone feels it")
                } else s.run("tps", 1500)
                for (camp in camps) server.awaitLog(Regex("buildtest ${camp.number} done.*"), Duration.ofSeconds(240), from)
                val log = server.readLog().substring(from).lines()
                log.filter { "buildtest" in it && "done" in it }.forEach { assertTrue("problems=0 " in it, it) }
                // Folia only says how busy each region is. Nothing to compare that with, so it's printed and not judged.
                if (server.platform != "paper") log.filter { Regex("(?i)utili|TPS").containsMatchIn(it) }.take(8).forEach { println("PASS? ${it.take(200)}") }
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
