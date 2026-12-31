package dev.femtowns.plugin.live

import dev.femtowns.plugin.buildings.Post
import java.nio.file.Files
import java.time.Duration
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The explorer, in a normal world with real places to find: paying, the daily limit, whether the place is really there, how long a search takes, and a crash. */
class ExplorerIT {
    private val s by lazy { TownScenes(normalWorld = true) }
    private lateinit var camp: TownScenes.Place
    private var market = 0

    /** Until this is said, or until the explorer's menu opens. */
    private fun talk(player: FakePlayerClient, answer: String): OpenedScreen? {
        val (x, z) = Post.EXPLORER.spot()
        val (frontX, frontZ) = Post.EXPLORER.front()
        s.put(player.username, camp.x + 300, camp.z, 2500)
        val before = player.spawnedEntityCount()
        s.run("execute in minecraft:overworld run tp ${player.username} ${camp.x + x + frontX * 2} $market ${camp.z + z + frontZ * 2}", 4000)
        val chat = player.chatCount()
        val since = player.openedScreenCount()
        for (villager in player.spawnedEntitiesSince(before).filter { it.type == "VILLAGER" }.distinctBy { it.id }) {
            player.interact(villager.id)
            Thread.sleep(700)
            player.openedScreensSince(since).firstOrNull { answer in it.title }?.let { return it }
            if (player.chatSince(chat).any { answer in it }) return null
        }
        throw AssertionError("Nobody on the market said '$answer': ${player.chatSince(chat)}")
    }

    private fun settings(hours: Int) {
        val file = s.server.serverDir.resolve("plugins/FemTowns/config.yml")
        Files.writeString(file, Files.readString(file).replace(Regex("(?m)^  hours: \\d+"), "  hours: $hours"))
        s.console("femtowns reload", "reloaded")
    }

    private fun sure(player: FakePlayerClient, kind: String) = s.press(player, talk(player, "Explorer")!!, kind, "Explorer")

    /** True when there was one. [structure] is what the game calls it. */
    private fun asked(player: FakePlayerClient, kind: String, structure: String, price: Int): Boolean {
        val money = s.balance(player)
        val sure = sure(player, kind)
        val chat = player.chatCount()
        val from = s.server.readLog().length
        repeat(2) { player.clickContainerSlot(sure, TownScenes.YES) }
        val said = s.heard(player, chat, "Found one!|don't have to pay|went wrong", 180)
        val line = s.server.readLog().substring(from).lines().first { "asked the explorer" in it }.substringAfter("asked the explorer ")
        println("PASS? $line")
        assertTrue(Regex("at most (\\d+) ms").find(line)!!.groupValues[1].toInt() < 250, line)
        if ("Found one!" !in said) {
            assertTrue("nothing" in line, said)
            assertEquals(money, s.balance(player), "Paid for nothing")
            return false
        }
        s.heard(player, chat, "$kind: about [\\d,]+ blocks to the [a-z-]+ of Elm|$kind: very close to Elm")
        assertEquals(money - price, s.balance(player))
        val (x, z) = Regex(": (-?\\d+) (-?\\d+)\\.").find(line)!!.destructured
        assertTrue(hypot(x.toDouble() - camp.x, z.toDouble() - camp.z) <= 5000, line)
        val found = s.console("execute in minecraft:overworld positioned $x 64 $z run locate structure $structure", "The nearest|Could not find")
        val (realX, realZ) = checkNotNull(Regex("\\[(-?\\d+), (?:~|-?\\d+), (-?\\d+)]").find(found)) { found }.destructured
        assertTrue(abs(realX.toInt() - x.toInt()) <= 16 && abs(realZ.toInt() - z.toInt()) <= 16, "$line, but $found")
        return true
    }

    @Test
    fun `asking the explorer`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder")
            try {
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                val chat = staff.chatCount()
                val teleports = staff.teleportCount()
                staff.sendCommand("femtowns findcamp")
                val number = Regex("(?i)camp #?(\\d+)").find(s.heard(staff, chat, "(?i)camp #?\\d+", 90))!!.groupValues[1].toInt()
                Thread.sleep(8000)
                val (x, z) = Regex("#$number at (-?\\d+), (-?\\d+)").find(s.ask(staff, "femtowns camps", "#$number at"))!!.destructured
                camp = TownScenes.Place(number, x.toInt(), z.toInt())
                s.floor = floor(staff.awaitTeleport("the camp", teleports) { abs(it[0] - camp.x) < 10 && abs(it[2] - camp.z) < 10 }[1]).toInt()
                s.buy(founder, camp, "Elm")
                s.grow(founder, "Elm")
                s.grow(founder, "Elm", money = 10_000, to = "Township")
                market = s.floor + Regex("MARKET (-?\\d+)").find(s.checkBuildings(camp))!!.groupValues[1].toInt()
                Thread.sleep(12_000)

                s.run("eco set Founder 50", 500)
                var since = founder.chatCount()
                founder.clickContainerSlot(sure(founder, "Ruined portal"), TownScenes.YES)
                s.heard(founder, since, "don't have enough money")
                s.run("eco set Founder 10000", 500)
                val near = listOf("Ruined portal" to "#minecraft:ruined_portal", "Shipwreck" to "#minecraft:shipwreck", "Desert temple" to "minecraft:desert_pyramid", "Igloo" to "minecraft:igloo", "Traveller camp" to "femtowns:camp")
                // The first one counts for the day.
                assertTrue(asked(founder, near[0].first, near[0].second, 100))
                since = founder.chatCount()
                assertEquals(null, talk(founder, "One a day! Come back in 24"))
                s.heard(founder, since, "Ruined portal: ")
                settings(hours = 0)
                val found = near.drop(1).count { (kind, structure) -> asked(founder, kind, structure, 100) }
                assertTrue(found >= 2, "Only $found of 4")
                // The same kind again is another one.
                asked(founder, near[0].first, near[0].second, 100)
                println("PASS a Township's explorer")

                s.grow(founder, "Elm", money = 30_000, to = "Market Town")
                Thread.sleep(12_000)
                val far = listOf("Ocean monument" to "minecraft:monument", "Trail ruins" to "minecraft:trail_ruins", "Trial chambers" to "minecraft:trial_chambers", "Woodland mansion" to "minecraft:mansion")
                assertTrue(far.count { (kind, structure) -> asked(founder, kind, structure, 500) } >= 2)
                println("PASS a Market Town's explorer")
            } finally { listOf(staff, founder).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)

            // Killed right before paying: a free tip, and nothing paid.
            settings(hours = 24)
            server.javaOptions = listOf("-Dfemtowns.pause-at=tip-paying")
            server.restart()
            val rival = s.join("Rival")
            Thread.sleep(4000)
            s.run("eco set Rival 1000", 2000)
            val from = server.readLog().length
            rival.clickContainerSlot(sure(rival, "Trial chambers"), TownScenes.YES)
            server.awaitLog(Regex("Waiting at 'tip-paying'"), Duration.ofSeconds(180), from)
            server.crash()
            runCatching { rival.close() }
            server.javaOptions = emptyList()
            server.startAgain()
            s.join("Rival").use { back ->
                Thread.sleep(3000)
                val since = back.chatCount()
                assertEquals(null, talk(back, "One a day!"))
                s.heard(back, since, "Trial chambers: ")
            }
            Thread.sleep(500)
            server.stopAndAssertClean()
        }
    }
}
