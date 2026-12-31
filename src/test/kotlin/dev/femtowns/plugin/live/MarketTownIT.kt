package dev.femtowns.plugin.live

import dev.femtowns.plugin.buildings.Post
import java.nio.file.Files
import java.time.Duration
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The last stage: paying, the yards that stay, the new buildings and the guard, and everything that gets better. */
class MarketTownIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place

    /** [where] is a selector without the type, seen from the fire. */
    private fun villagers(staff: FakePlayerClient, where: String): Int {
        val count = s.ask(staff, "execute in minecraft:overworld positioned ${camp.x} ${TownScenes.FLOOR} ${camp.z} if entity @e[type=villager,$where]", "execute.conditional")
        return Regex("pass_count (\\d+)").find(count)?.groupValues?.get(1)?.toInt() ?: 0
    }

    /** Talks to everyone near this post until this is said, or until a menu with this title opens. */
    private fun talk(player: FakePlayerClient, post: Post, answer: String): OpenedScreen? {
        val (x, z) = post.spot()
        val (frontX, frontZ) = post.front()
        s.put(player.username, camp.x + 300, camp.z, 2500)
        val before = player.spawnedEntityCount()
        s.put(player.username, camp.x + floor(x).toInt() + frontX * 2, camp.z + floor(z).toInt() + frontZ * 2, 3500)
        val chat = player.chatCount()
        val since = player.openedScreenCount()
        for (villager in player.spawnedEntitiesSince(before).filter { it.type == "VILLAGER" }.distinctBy { it.id }) {
            player.interact(villager.id)
            Thread.sleep(700)
            player.openedScreensSince(since).firstOrNull { answer in it.title }?.let { return it }
            if (player.chatSince(chat).any { answer in it }) return null
        }
        throw AssertionError("Nobody at $post said '$answer': ${player.chatSince(chat)}")
    }

    /** From a camp to a Township. */
    private fun township(founder: FakePlayerClient) {
        s.buy(founder, camp, "Elm")
        s.grow(founder, "Elm")
        s.grow(founder, "Elm", money = 10_000, to = "Township")
    }

    @Test
    fun `growing to a Market Town`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                s.run("gamerule mob_griefing false")
                camp = s.camp(staff, 520, 520)
                township(founder)
                // Something of theirs in both yards, which has to stay.
                val theirs = listOf(20 to 20, -20 to -20)
                for ((dx, dz) in theirs) s.setBlock(camp.x + dx, TownScenes.FLOOR, camp.z + dz, "diamond_block")

                val sure = s.untilSureToGrow(founder, "Elm", money = 22_500, to = "Market Town")
                val chat = founder.chatCount()
                repeat(2) { founder.clickContainerSlot(sure, TownScenes.YES) }
                s.heard(founder, chat, "Elm is a Market Town now", 240)
                assertEquals(2500, s.balance(founder))
                founder.clickContainerSlot(sure, TownScenes.YES)
                Thread.sleep(1500)
                assertEquals(2500, s.balance(founder), "Paid twice")
                assertTrue(founder.chatSince(chat).none { "yard now" in it }, "There's no new yard")
                for ((dx, dz) in theirs) assertEquals("minecraft:diamond_block", s.block(camp.x + dx, TownScenes.FLOOR, camp.z + dz))
                assertTrue("problems=0 " in s.checkBuildings(camp), "Something's wrong with the buildings")
                println("PASS growing to a Market Town")

                // Leader, trader, innkeeper and five workers at the fire, and the others at their buildings.
                s.put("Staff", camp.x + 3, camp.z + 3, 13_000)
                assertEquals(8, villagers(staff, "distance=..20"))
                assertEquals(1, villagers(staff, "x=${camp.x - 32},y=${TownScenes.FLOOR - 5},z=${camp.z + 17},dx=15,dy=25,dz=15"))
                assertEquals(null, talk(rival, Post.GUARD, "Welcome to Elm"))
                println("PASS everyone who lives there")

                better(founder, rival)
            } finally { listOf(staff, founder, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1500)
            server.stopAndAssertClean()
        }
    }

    private fun better(founder: FakePlayerClient, visitor: FakePlayerClient) {
        // Half worn is 50, and 20 percent off.
        s.run("clear Rival"); s.run("eco set Rival 1000"); s.run("give Rival diamond_pickaxe[damage=780]", 800)
        visitor.selectHotbarSlot(0)
        val question = talk(visitor, Post.SMITH, "Smith")!!
        var chat = visitor.chatCount()
        visitor.clickContainerSlot(question, TownScenes.YES)
        s.heard(visitor, chat, "good as new")
        assertEquals(960, s.balance(visitor))

        val meals = s.talkToLeader(visitor, camp, "Innkeeper")
        chat = visitor.chatCount()
        visitor.clickContainerSlot(meals, visitor.slotOf(meals, "Traveller's stew"))
        s.heard(visitor, chat, "keeps you going for 20 minutes")

        // One normal thing, and one rare one that's gone after one sale.
        Files.writeString(
            s.server.serverDir.resolve("plugins/FemTowns/trades.yml"),
            "goods-in-a-camp: 3\nstock: 3\nper-player: 2\ngoods:\n  ice: { item: packed_ice, amount: 16, price: 60 }\nrare:\n  star: { item: nether_star, amount: 1, price: 300 }\n",
        )
        s.console("femtowns reload", "reloaded")
        s.run("eco set Founder 1000", 500)
        fun buy(): Int {
            val page = s.press(founder, s.talkToLeader(founder, camp, "Trader"), "1 x", "Trader")
            return founder.chatCount().also { founder.clickContainerSlot(page, TownScenes.YES) }
        }
        s.heard(founder, buy(), "Here you go: 1 x")
        assertEquals(700, s.balance(founder))
        s.heard(founder, buy(), "just bought the last one")
        assertEquals(700, s.balance(founder))
        println("PASS cheaper repairs, longer meals and something rare")
    }

    @Test
    fun `a crash never leaves half a Market Town`() {
        s.server.use { server ->
            s.start()
            s.join("Staff").use { staff -> s.makeStaff("Staff"); s.run("gamerule mob_griefing false"); camp = s.camp(staff, 520, 520) }
            s.join("Founder").use(::township)
            Thread.sleep(1000)
            server.javaOptions = listOf("-Dfemtowns.pause-at=grow-paid")
            server.restart()
            val founder = s.join("Founder")
            Thread.sleep(3000)
            val sure = s.untilSureToGrow(founder, "Elm", money = 22_500, to = "Market Town")
            val from = server.readLog().length
            founder.clickContainerSlot(sure, TownScenes.YES)
            server.awaitLog(Regex("Waiting at 'grow-paid'"), Duration.ofSeconds(60), from)
            Thread.sleep(1000)
            server.crash()
            runCatching { founder.close() }
            server.javaOptions = emptyList()
            server.startAgain()
            s.join("Founder").use { back ->
                s.put("Founder", camp.x + 3, camp.z + 3, 3000)
                server.awaitLog(Regex("The buildings of Elm are finished"), Duration.ofSeconds(240))
                s.console("femtowns info Elm", "Stage: 4 ")
                val money = s.balance(back)
                println("Killed at 'grow-paid': balance=$money")
                assertTrue(money == 2500 || money == 22_500, "$money")
                assertTrue("problems=0 " in s.checkBuildings(camp))
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
