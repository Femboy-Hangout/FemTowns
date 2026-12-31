package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The worker of a Homestead: picking one, taking what they made, a paused town, and crashes while they hand it over. */
class WorkersIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place

    private fun skip(days: Int) = s.console("femtowns skipdays town Elm $days", "as if $days days")

    /** From `/town`, which works anywhere, also when tapping a villager doesn't. */
    private fun page(player: FakePlayerClient, title: String = "Lumberjack") = s.press(player, s.town(player, "Elm"), "Workers", title)

    private fun here(player: FakePlayerClient) = s.put(player.username, camp.x + 3, camp.z + 3)

    private fun take(player: FakePlayerClient, answer: String): String {
        val menu = page(player)
        val chat = player.chatCount()
        player.clickContainerSlot(menu, TAKE)
        return s.heard(player, chat, answer).also { Thread.sleep(800) }
    }

    private fun villagers(staff: FakePlayerClient): Int {
        s.put("Staff", camp.x + 3, camp.z + 3, 12_000)
        val count = s.ask(staff, "execute in minecraft:overworld positioned ${camp.x} -60 ${camp.z} if entity @e[type=villager,distance=..20]", "execute.conditional")
        return Regex("pass_count (\\d+)").find(count)!!.groupValues[1].toInt()
    }

    @Test
    fun `a worker of a town`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                s.run("gamerule mob_griefing false")
                camp = s.camp(staff, 520, 520)
                assertEquals(3, villagers(staff))
                s.buy(founder, camp, "Elm")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                helper.clickContainerSlot(s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm"), 12)
                s.grow(founder, "Elm")
                s.heard(founder, 0, "someone new at the fire")
                s.run("eco set Founder 1000"); s.run("clear Founder"); s.run("clear Helper")
                assertEquals(4, villagers(staff), "There's a worker now")
                assertTrue("[workers.yml]" !in server.readLog(), "Something is wrong in workers.yml")
                picking(founder, helper, rival)
                taking(founder, helper)
                pausing(founder)
                changing(founder)
                assertEquals(4, villagers(staff))
            } finally { listOf(staff, founder, helper, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            crashing()
            s.join("Staff").use { staff ->
                assertEquals(4, villagers(staff), "After all those starts")
                s.console("femtowns remove Elm confirm", "is a traveller camp again")
                assertEquals(3, villagers(staff), "The worker is still there")
            }
            Thread.sleep(500)
            server.stopAndAssertClean()
        }
    }

    private fun picking(founder: FakePlayerClient, helper: FakePlayerClient, rival: FakePlayerClient) {
        for ((player, answer) in listOf(rival to "I work for Elm", helper to "I don't have a job yet")) {
            val chat = player.chatCount()
            runCatching { s.talkToLeader(player, camp, "nothing") }
            s.heard(player, chat, answer)
        }
        val kinds = s.talkToLeader(founder, camp, "Pick a worker", tap = true)
        val sure = s.press(founder, kinds, 11, "Lumberjack")
        val chat = founder.chatCount()
        repeat(2) { founder.clickContainerSlot(sure, TownScenes.YES) }
        s.heard(founder, chat, "Lumberjack: I'll get to work! First up: ")
        s.talkToLeader(founder, camp, "Lumberjack")
        s.talkToLeader(helper, camp, "Lumberjack")
        println("PASS picking a worker")
    }

    private fun taking(founder: FakePlayerClient, helper: FakePlayerClient) {
        here(founder); here(helper)
        assertEquals(0, founder.countItems())
        skip(1)
        take(founder, "Here you go: 16 x")
        assertEquals(16, founder.countItems())
        // From far away you can look, not take.
        skip(1)
        s.put("Founder", camp.x + 300, camp.z, 2500)
        take(founder, "have to be in Elm")
        assertEquals(16, founder.countItems())
        here(founder)

        // Both at the same moment, and each of them twice.
        skip(4)
        s.run("clear Founder", 800)
        val menus = listOf(founder, helper).map { it to page(it) }
        // A helper only sees that one button, in the middle.
        for ((player, menu) in menus) repeat(2) { player.clickContainerSlot(menu, if (player === founder) TAKE else 13) }
        Thread.sleep(2500)
        assertEquals(listOf(0, 48), listOf(founder.countItems(), helper.countItems()).sorted(), "Three days, for one of them")

        // Something else to make: what's done stays what it was.
        s.run("clear Founder"); s.run("clear Helper", 800)
        purse(founder)
        skip(1)
        s.press(founder, page(founder), BIRCH, "Lumberjack")
        skip(1)
        val both = take(founder, "Here you go: ")
        assertEquals(2, Regex("16 x").findAll(both).count(), both)
        assertEquals(32, founder.countItems())

        // Room for four more, and then for nothing.
        skip(1)
        s.run("clear Founder"); s.run("give Founder dirt ${64 * 35}"); s.run("give Founder birch_log 60", 1000)
        val full = 64 * 35 + 60
        var chat = founder.chatCount()
        take(founder, "Here you go: 4 x")
        s.heard(founder, chat, "can't carry the other 12")
        assertEquals(full + 4, founder.countItems())
        take(founder, "can't carry anything more")
        assertEquals(full + 4, founder.countItems())
        s.run("clear Founder", 800)
        take(founder, "Here you go: 12 x")
        assertEquals(12, founder.countItems())
        println("PASS taking what a worker made")
    }

    private fun purse(founder: FakePlayerClient) {
        val chat = founder.chatCount()
        founder.clickContainerSlot(s.press(founder, s.town(founder, "Elm"), "The town's purse", "purse"), 12)
        s.heard(founder, chat, "in the purse of Elm")
        Thread.sleep(500)
    }

    /** The purse is empty, so this week isn't paid. What was made before that stays, and nothing is made after it. */
    private fun pausing(founder: FakePlayerClient) {
        s.run("clear Founder", 800)
        skip(7)
        s.console("femtowns info Elm", "not paid, so the town is paused")
        take(founder, "Here you go: 48 x")
        skip(5)
        // Nothing to take: that button only opens the same page.
        s.press(founder, page(founder), TAKE, "Lumberjack")
        purse(founder)
        s.press(founder, page(founder), TAKE, "Lumberjack")
        skip(1)
        take(founder, "Here you go: 16 x")
        assertEquals(64, founder.countItems())
        println("PASS a paused town")
    }

    private fun changing(founder: FakePlayerClient) {
        skip(1)
        var chat = founder.chatCount()
        founder.clickContainerSlot(page(founder), CHANGE)
        s.heard(founder, chat, "out of the storage first")
        take(founder, "Here you go: 16 x")
        // The lumberjack isn't in the list: they're here already.
        val sure = s.press(founder, s.press(founder, page(founder), CHANGE, "Pick a worker"), 12, "Fisher")
        chat = founder.chatCount()
        founder.clickContainerSlot(sure, TownScenes.YES)
        s.heard(founder, chat, "I'll get to work")
        s.talkToLeader(founder, camp, "Fisher")
        chat = founder.chatCount()
        // Take, cod, salmon, another worker: four in the middle.
        founder.clickContainerSlot(page(founder, "Fisher"), 14)
        s.heard(founder, chat, "again in 7 day")
        println("PASS another worker")
    }

    /** Killed right after it left the storage, and when they just got it. */
    private fun crashing() {
        for (step in listOf("work-taken", "work-given")) {
            s.server.javaOptions = listOf("-Dfemtowns.pause-at=$step")
            s.server.restart()
            // Leaving saves their empty inventory, or the crash brings back what they had before.
            s.join("Founder").use { Thread.sleep(3000); s.run("clear Founder"); s.run("eco set Founder 1000", 500) }
            Thread.sleep(1000)
            val founder = s.join("Founder")
            Thread.sleep(3000)
            here(founder)
            if (step == "work-taken") purse(founder)
            skip(1)
            val menu = page(founder, "Fisher")
            val from = s.server.readLog().length
            founder.clickContainerSlot(menu, TAKE)
            s.server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(30), from)
            Thread.sleep(1000)
            s.server.crash()
            runCatching { founder.close() }
            s.server.javaOptions = emptyList()
            s.server.startAgain()
            s.join("Founder").use { back ->
                if (step == "work-taken") s.heard(back, 0, "Fisher: You forgot something last time! Here: 8 x") else Thread.sleep(6000)
                Thread.sleep(1500)
                println("Killed at '$step': items=${back.countItems()}")
                assertEquals(8, back.countItems(), step)
                assertTrue(step == "work-taken" || back.chatSince(0).none { "You forgot" in it }, "Twice")
                // And it isn't in the storage anymore either.
                s.press(back, page(back, "Fisher"), TAKE, "Fisher")
            }
            Thread.sleep(1000)
            s.join("Founder").use { back -> Thread.sleep(5000); assertTrue(back.chatSince(0).none { "You forgot" in it }, "Twice") }
            Thread.sleep(500)
        }
        println("PASS crashes while a worker hands something over")
    }

    private companion object {
        /** Take, oak, birch, spruce, another worker. A fisher has one less, and it still starts there. */
        const val TAKE = 11
        const val BIRCH = 13
        const val CHANGE = 15
    }
}
