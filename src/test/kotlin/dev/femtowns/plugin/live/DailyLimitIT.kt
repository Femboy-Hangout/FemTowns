package dev.femtowns.plugin.live

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** At most so many new towns a day: also for two people who buy at once, after giving up and after a restart. Can fail when it runs over midnight. */
class DailyLimitIT {
    private val s by lazy { TownScenes() }

    private fun limit(perDay: Int) {
        val file = s.server.serverDir.resolve("plugins/FemTowns/config.yml")
        Files.writeString(file, Files.readString(file).replace(Regex("(?m)^  new-per-day: \\d+"), "  new-per-day: $perDay"))
        s.console("femtowns reload", "reloaded")
    }

    @Test
    fun `one new town a day`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val rival = s.join("Rival")
            val second: TownScenes.Place
            try {
                s.makeStaff("Staff")
                val first = s.camp(staff, 520, 520)
                second = s.camp(staff, 520, 1032)
                limit(1)
                Thread.sleep(4000)
                for (name in listOf("Founder", "Rival")) { s.rich(name); s.console("femtowns allow $name", "without waiting") }
                // Both are at the last question, and there's room for one.
                val theirs = s.untilSure(rival, s.talkToLeader(rival, second, "Traveller camp"), "Oak")
                val ours = s.untilSure(founder, s.talkToLeader(founder, first, "Traveller camp"), "Elm")
                var chat = founder.chatCount()
                founder.clickContainerSlot(ours, TownScenes.YES)
                s.heard(founder, chat, "Elm is yours now", 30)
                chat = rival.chatCount()
                rival.clickContainerSlot(theirs, TownScenes.YES)
                s.heard(rival, chat, "Only 1 new town.* Try again in \\d+ hour")
                assertEquals(1000, s.balance(rival), "They paid for nothing")
                println("PASS the second one that day is refused, and pays nothing")
                s.console("femtowns remove Elm confirm", "Elm")
                Thread.sleep(5000)
            } finally { listOf(staff, founder, rival).forEach { runCatching { it.close() } } }

            server.restart()
            s.join("Rival").use { again ->
                assertTrue(runCatching { s.untilSure(again, s.talkToLeader(again, second, "Traveller camp"), "Oak") }.isFailure, "A town that's gone still counts for today")
                limit(0)
                s.buy(again, second, "Oak")
                println("PASS still refused after a restart, and 0 is no limit")
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
