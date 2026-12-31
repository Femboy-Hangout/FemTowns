package dev.femtowns.plugin.live

import java.nio.file.Files
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The trader and the innkeeper: buying from a real villager, the stock, visitors, a paused town, and a crash while paying. */
class TraderIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place

    /** One good for sure, so the test knows what he has. Pages with one button have it at 13. */
    private fun sell(good: String) {
        val file = s.server.serverDir.resolve("plugins/FemTowns/trades.yml")
        Files.writeString(file, "goods-in-a-camp: 3\nstock: 3\nper-player: 2\ngoods:\n  ice: $good\nrare: {}\n")
        s.console("femtowns reload", "reloaded")
    }

    private fun trader(player: FakePlayerClient) = s.talkToLeader(player, camp, "Trader")

    private fun yes(player: FakePlayerClient, page: OpenedScreen, clicks: Int = 1): Int {
        val sure = s.press(player, page, 13, "Trader")
        val chat = player.chatCount()
        repeat(clicks) { player.clickContainerSlot(sure, TownScenes.YES) }
        return chat
    }

    @Test
    fun `buying from the trader and the innkeeper`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                camp = s.camp(staff, 520, 520)
                // Before it's a town they only talk.
                val before = rival.chatCount()
                runCatching { s.talkToLeader(rival, camp, "nothing") }
                assertTrue(rival.chatSince(before).any { "Our leader does the talking" in it }, "${rival.chatSince(before)}")
                s.buy(founder, camp, "Elm")
                Thread.sleep(2000)
                // What's in the jar works, and has three goods.
                val real = trader(founder)
                assertTrue("[trades.yml]" !in server.readLog(), "Something is wrong in trades.yml: " + server.readLog().lines().filter { "[trades.yml]" in it })
                s.press(founder, real, 13, "Trader")
                sell("{ item: packed_ice, amount: 16, price: 60 }")
                shopping(founder, rival)
                eating(founder, rival)
            } finally { listOf(staff, founder, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            crashing()
            s.join("Staff").use { staff ->
                // Still everyone once, also after all those starts and all that talking. The fourth is the worker of a Homestead.
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                s.put("Staff", camp.x + 3, camp.z + 3, 12_000)
                val count = s.ask(staff, "execute in minecraft:overworld positioned ${camp.x} -60 ${camp.z} if entity @e[type=villager,distance=..20]", "execute.conditional")
                assertTrue("pass_count 4" in count, count)
            }
            Thread.sleep(500)
            server.stopAndAssertClean()
        }
    }

    private fun shopping(founder: FakePlayerClient, rival: FakePlayerClient) {
        for (name in listOf("Founder", "Rival")) { s.run("clear $name"); s.run("eco set $name 59", 500) }
        var chat = yes(founder, trader(founder))
        s.heard(founder, chat, "don't have enough money")
        s.run("eco set Founder 1000"); s.run("eco set Rival 1000", 500)
        chat = yes(founder, trader(founder), clicks = 2)
        s.heard(founder, chat, "Here you go: 16 x")
        Thread.sleep(800)
        assertEquals(940 to 16, s.balance(founder) to founder.countItems(), "A double click")
        // A full inventory costs nothing.
        s.run("give Founder cobbled_deepslate ${64 * 35}", 800)
        s.run("give Founder dirt 64", 500); s.run("clear Founder packed_ice", 300); s.run("give Founder dirt 64", 800)
        chat = yes(founder, trader(founder))
        s.heard(founder, chat, "can't carry that")
        assertEquals(940, s.balance(founder))
        s.run("clear Founder", 500)
        // One left for the founder and two for visitors, but only two of the three are left. Both at the same moment.
        val one = s.press(founder, trader(founder), 13, "Trader")
        val two = s.press(rival, trader(rival), 13, "Trader")
        val said = rival.chatCount()
        chat = founder.chatCount()
        founder.clickContainerSlot(one, TownScenes.YES); rival.clickContainerSlot(two, TownScenes.YES)
        s.heard(founder, chat, "Here you go"); s.heard(rival, said, "Here you go")
        chat = yes(founder, trader(founder))
        s.heard(founder, chat, "just bought the last one|keep some for the others")
        chat = yes(rival, trader(rival))
        s.heard(rival, chat, "just bought the last one")
        assertEquals(listOf(880, 940), listOf(s.balance(founder), s.balance(rival)))
        assertEquals(listOf(16, 16), listOf(founder.countItems(), rival.countItems()))
        println("PASS the trader")
    }

    private fun eating(founder: FakePlayerClient, rival: FakePlayerClient) {
        s.run("effect give Rival minecraft:hunger 20 200 true", 6000)
        val money = s.balance(rival)
        val menu = s.talkToLeader(rival, camp, "Innkeeper")
        val effects = rival.effectCount()
        val chat = rival.chatCount()
        repeat(2) { rival.clickContainerSlot(menu, 13) }
        s.heard(rival, chat, "keeps you going for 10 minutes")
        Thread.sleep(800)
        assertEquals(money - 25, s.balance(rival))
        assertTrue(rival.effectsSince(effects).any { "SPEED" in it.uppercase() }, "${rival.effectsSince(effects)}")
        val again = rival.chatCount()
        runCatching { s.talkToLeader(rival, camp, "Innkeeper") }
        s.heard(rival, again, "You just ate")
        // Nobody sells in a paused town.
        s.grow(founder, "Elm")
        s.console("femtowns skipdays town Elm 7", "as if 7 days")
        val closed = founder.chatCount()
        runCatching { s.talkToLeader(founder, camp, "Trader") }
        s.heard(founder, closed, "Trader: I'm closed"); s.heard(founder, closed, "The kitchen is closed")
        val purse = s.press(founder, s.town(founder, "Elm"), "The town's purse", "purse")
        val paid = founder.chatCount()
        founder.clickContainerSlot(purse, 12)
        s.heard(founder, paid, "in the purse of Elm")
        s.talkToLeader(founder, camp, "Trader")
        println("PASS the innkeeper, and a paused town")
    }

    /** Killed right before paying, right after it, and when they just got it. They have what they bought every time, once. */
    private fun crashing() {
        // More to sell: another name counts as another good.
        for ((number, step) in listOf("trade-paying", "trade-paid", "trade-given").withIndex()) {
            s.server.javaOptions = listOf("-Dfemtowns.pause-at=$step")
            s.server.restart()
            sell("{ item: ${listOf("blue_ice", "mud_bricks", "mycelium")[number]}, amount: 16, price: 60 }")
            Files.writeString(s.server.serverDir.resolve("plugins/FemTowns/trades.yml"), Files.readString(s.server.serverDir.resolve("plugins/FemTowns/trades.yml")).replace("  ice:", "  crash$number:"))
            s.console("femtowns reload", "reloaded")
            // Leaving saves their empty inventory, or the crash brings back what they had before.
            s.join("Rival").use { Thread.sleep(2000); s.run("clear Rival"); s.run("eco set Rival 1000", 2000) }
            Thread.sleep(1000)
            val rival = s.join("Rival")
            Thread.sleep(2000)
            val from = s.server.readLog().length
            yes(rival, trader(rival))
            s.server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(30), from)
            Thread.sleep(1500)
            s.server.crash()
            runCatching { rival.close() }
            s.server.javaOptions = emptyList()
            s.server.startAgain()
            s.join("Rival").use { back ->
                if (step != "trade-given") s.heard(back, 0, "You forgot something last time") else Thread.sleep(5000)
                Thread.sleep(1500)
                val money = s.balance(back)
                println("Killed at '$step': balance=$money items=${back.countItems()}")
                assertEquals(16, back.countItems())
                assertTrue(money == 1000 || step != "trade-paying" && money == 940, "$money")
            }
            Thread.sleep(1000)
            s.join("Rival").use { back -> Thread.sleep(5000); assertTrue(back.chatSince(0).none { "You forgot" in it }, "Twice") }
            Thread.sleep(500)
        }
        println("PASS crashes while buying from the trader")
    }
}
