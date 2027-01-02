package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Growing a Homestead to a Township: paying, crashes, two yards, the smith in the smithy, and giving it up. */
class TownshipIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place
    private val floor = TownScenes.FLOOR

    /** How many villagers are in the smithy, 13 to 2 west and 30 to 16 north of the fire. */
    private fun smiths(staff: FakePlayerClient): Int {
        s.put("Staff", camp.x + 3, camp.z - 13, 13_000)
        val count = s.ask(staff, "execute in minecraft:overworld if entity @e[type=villager,x=${camp.x - 13},y=${floor - 5},z=${camp.z - 30},dx=11,dy=14,dz=14]", "execute.conditional")
        return Regex("pass_count (\\d+)").find(count)?.groupValues?.get(1)?.toInt() ?: 0
    }

    /** Null when they could break a block there, otherwise what they're told. */
    private fun refused(player: FakePlayerClient, dx: Int, dz: Int): String? {
        val (x, z) = camp.x + dx to camp.z + dz
        s.run("clear ${player.username}")
        s.setBlock(x, floor, z, "dirt")
        s.put(player.username, x, z - 2)
        val chat = player.chatCount()
        player.breakBlock(x, floor, z)
        Thread.sleep(2200)
        val gone = s.block(x, floor, z) == "minecraft:air"
        val told = listOf("only build in the yard", "Only its founder and helpers", "not allowed to break").firstOrNull { text -> player.chatSince(chat).any { text in it } }
        assertTrue(gone != (told != null), "${player.username} at $dx $dz: gone=$gone, ${player.chatSince(chat)}")
        return told
    }

    private fun smith(player: FakePlayerClient, answer: String) = talk(player, answer, -8)

    /** In front of the stalls, inside the stable. */
    private fun stablehand(player: FakePlayerClient, answer: String) = talk(player, answer, 7)

    /** Talks to whoever is in the building at [dx] until this is said, or until a menu with this title opens. */
    private fun talk(player: FakePlayerClient, answer: String, dx: Int): OpenedScreen? {
        s.put(player.username, camp.x + 300, camp.z, 2500)
        val before = player.spawnedEntityCount()
        s.put(player.username, camp.x + dx, camp.z - 22, 3500)
        val chat = player.chatCount()
        val since = player.openedScreenCount()
        for (villager in player.spawnedEntitiesSince(before).filter { it.type == "VILLAGER" }.distinctBy { it.id }) {
            player.interact(villager.id)
            Thread.sleep(700)
            player.openedScreensSince(since).firstOrNull { answer in it.title }?.let { return it }
            if (player.chatSince(chat).any { answer in it }) return null
        }
        throw AssertionError("Nobody at $dx said '$answer': ${player.chatSince(chat)}")
    }

    @Test
    fun `growing to a Township`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                s.run("gamerule mob_griefing false")
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.grow(founder, "Elm")
                for (player in listOf(founder, rival)) s.run("effect give ${player.username} minecraft:haste infinite 100 true")
                assertEquals("only build in the yard", refused(founder, -20, -20), "That yard isn't there yet")
                assertEquals(0, smiths(staff))

                for ((dx, dz) in listOf(17 to 17, 32 to 17, 17 to 32, 32 to 32)) assertTrue(s.hasPost(camp, dx, dz), "No post at $dx $dz")
                assertEquals("minecraft:oak_sign", s.block(camp.x + 18, floor, camp.z + 17))
                assertTrue(!s.hasPost(camp, -17, -17), "That yard isn't there yet")
                // What's in the corners before the yard opens counts as its ground: a post goes on top, and next to shallow water.
                s.setBlock(camp.x - 32, floor, camp.z - 32, "gold_block")
                s.setBlock(camp.x - 17, floor, camp.z - 32, "water")
                // And someone took a post away.
                for (up in 2 downTo 0) s.setBlock(camp.x + 32, floor + up, camp.z + 32, "air")

                // Something of theirs in the first yard, which has to stay.
                s.setBlock(camp.x + 20, floor, camp.z + 20, "diamond_block")
                val sure = s.untilSureToGrow(founder, "Elm", money = 10_000, to = "Township")
                val chat = founder.chatCount()
                repeat(2) { founder.clickContainerSlot(sure, TownScenes.YES) }
                s.heard(founder, chat, "Elm is a Township now", 240)
                s.heard(founder, chat, Regex.escape("a second yard now, in the north-west (x ${camp.x - 24}, z ${camp.z - 24})"))
                Thread.sleep(3000)
                for ((dx, dz) in listOf(-17 to -17, -32 to -17, -18 to -32)) assertTrue(s.hasPost(camp, dx, dz), "No post at $dx $dz")
                assertEquals("minecraft:lantern", s.block(camp.x - 32, floor + 3, camp.z - 32), "No post on the gold")
                assertEquals("minecraft:gold_block", s.block(camp.x - 32, floor, camp.z - 32))
                assertTrue("Town yard" in s.console("execute in minecraft:overworld run data get block ${camp.x - 18} $floor ${camp.z - 17} front_text", "block data"), "No sign")
                assertTrue(!s.hasPost(camp, 32, 32), "The post they took away came back")
                println("PASS posts and signs")
                assertEquals(2500, s.balance(founder))
                assertEquals("minecraft:diamond_block", s.block(camp.x + 20, floor, camp.z + 20))
                // The question about the Homestead's upgrade is old now.
                founder.clickContainerSlot(sure, TownScenes.YES)
                Thread.sleep(1500)
                assertEquals(2500, s.balance(founder), "Paid twice")
                assertTrue("problems=0 " in s.checkBuildings(camp), "Something's wrong with the buildings")

                for ((dx, dz) in listOf(17 to 17, -17 to -17, -32 to -32)) assertEquals(null, refused(founder, dx, dz), "$dx $dz")
                for ((dx, dz) in listOf(-16 to -20, -33 to -20, 16 to 20)) assertEquals("only build in the yard", refused(founder, dx, dz), "$dx $dz")
                assertTrue(refused(rival, -20, -20) != null)
                println("PASS two yards")

                assertEquals(1, smiths(staff))
                horses(staff, founder, rival)
                repairing(founder, rival)
                // The builders send the smith away, and afterwards there's one again.
                s.console("femtowns repair Elm", "Elm")
                Thread.sleep(20_000)
                assertEquals(1, smiths(staff), "After a repair")
                assertTrue(!s.hasPost(camp, 32, 32), "The repair put a post back")

                val workers = s.press(founder, s.town(founder, "Elm"), "Workers", "Workers")
                assertTrue(workers.title.isNotEmpty())
            } finally { listOf(staff, founder, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1500)
            server.restart()
            val again = s.join("Staff"); val buyer = s.join("Rival")
            try {
                assertEquals(1, smiths(again), "After a restart")
                s.console("femtowns remove Elm confirm", "is a traveller camp again")
                assertEquals(0, smiths(again), "The smith is still there")
                s.buy(buyer, camp, "Oak", money = 11_000)
                // 500, 2500 and 7500: what everything cost so far.
                assertEquals(500, s.balance(buyer))
                assertEquals(1, smiths(again), "No smith for the next founder")
                s.run("effect give Rival minecraft:haste infinite 100 true")
                assertEquals(null, refused(buyer, -20, -20))
                assertTrue("problems=0 " in s.checkBuildings(camp), "The buildings changed")
                println("PASS taking over a Township")
            } finally { listOf(again, buyer).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    /** [where] is from the fire: the stable, or where someone lets one out. */
    private fun horses(staff: FakePlayerClient, x: Int, z: Int, dx: Int, dz: Int, nbt: String = ""): Int {
        val count = s.ask(staff, "execute in minecraft:overworld if entity @e[type=horse,x=${camp.x + x},y=${floor - 5},z=${camp.z + z},dx=$dx,dy=14,dz=$dz$nbt]", "execute.conditional")
        return Regex("pass_count (\\d+)").find(count)?.groupValues?.get(1)?.toInt() ?: 0
    }

    /** Which horses there are around the town and where, from the fire. To see what's wrong when there's one too many. */
    private fun allHorses(staff: FakePlayerClient): String {
        val chat = staff.chatCount()
        for (data in listOf("Pos", "BukkitValues")) { staff.sendCommand("execute in minecraft:overworld as @e[type=horse,x=${camp.x},y=$floor,z=${camp.z},distance=..60] run data get entity @s $data"); Thread.sleep(1500) }
        return "fire at ${camp.x} ${camp.z}\n" + staff.chatSince(chat).joinToString("\n")
    }

    private fun horses(staff: FakePlayerClient, founder: FakePlayerClient, visitor: FakePlayerClient) {
        // Only the ones for sale: wild horses walk around there, and the camp has its own.
        val forSale = ",nbt={BukkitValues:{\"femtowns:camp\":${camp.number}}}" + (1..2).joinToString("") { ",nbt=!{BukkitValues:{\"femtowns:role\":\"horse$it\"}}" }
        fun inStable(): Int { s.put("Staff", camp.x + 3, camp.z - 13, 13_000); return horses(staff, 2, -30, 11, 14, forSale) }
        assertEquals(3, inStable())
        println("PASS? before: ${allHorses(staff)}")
        s.run("clear Founder"); s.run("clear Rival"); s.run("eco set Rival 1000"); s.run("eco set Founder 0", 500)

        // The founder's free one, clicked twice.
        val free = s.press(founder, stablehand(founder, "Stable")!!, "Your free horse", "Stable")
        var chat = founder.chatCount()
        repeat(2) { founder.clickContainerSlot(free, TownScenes.YES) }
        s.heard(founder, chat, "Take good care of it")
        Thread.sleep(1000)
        assertEquals(1, founder.countItems())
        assertEquals(3, inStable(), "That one doesn't come out of a stall")
        runCatching { founder.slotOf(stablehand(founder, "Stable")!!, "Your free horse") }.onSuccess { throw AssertionError("Another free horse") }

        // A visitor buys the first one: 250.
        val menu = stablehand(visitor, "Stable")!!
        runCatching { visitor.slotOf(menu, "Your free horse") }.onSuccess { throw AssertionError("A free horse for a visitor") }
        val sure = s.press(visitor, menu, 12, "Stable")
        chat = visitor.chatCount()
        repeat(2) { visitor.clickContainerSlot(sure, TownScenes.YES) }
        s.heard(visitor, chat, "Take good care of it")
        assertEquals(750, s.balance(visitor))
        assertEquals(1, visitor.countItems())
        val left = inStable()
        println("PASS? after selling one: ${allHorses(staff)}")
        assertEquals(2, left, "It's still in the stall")
        val second = s.press(visitor, stablehand(visitor, "Stable")!!, "horse", "Stable")
        chat = visitor.chatCount()
        visitor.clickContainerSlot(second, TownScenes.YES)
        s.heard(visitor, chat, "One horse a week")
        assertEquals(750, s.balance(visitor))

        // Outside the town. With a wall next to it there's no room.
        val (x, z) = camp.x + 90 to camp.z
        s.put("Rival", x, z, 3000)
        s.put("Staff", x + 3, z + 3, 2000)
        visitor.selectHotbarSlot((0..8).first { slot -> visitor.slotUpdatesSince(0).lastOrNull { it.containerId == 0 && it.slot == 36 + slot }?.item != null })
        s.setBlock(x + 3, floor, z, "stone")
        chat = visitor.chatCount()
        visitor.useItemOnBlock(x + 2, floor - 1, z)
        s.heard(visitor, chat, "not enough room for a horse")
        assertEquals(1, visitor.countItems())
        s.setBlock(x + 3, floor, z, "air")
        chat = visitor.chatCount()
        visitor.useItemOnBlock(x + 2, floor - 1, z)
        s.heard(visitor, chat, "There it is")
        Thread.sleep(1000)
        assertEquals(0, visitor.countItems(), "The item is still there")
        assertEquals(1, horses(staff, 80, -10, 20, 20, ",nbt={Tame:1b}"))
        println("PASS horses")
    }

    private fun repairing(founder: FakePlayerClient, visitor: FakePlayerClient) {
        s.run("clear Rival"); s.run("eco set Rival 1000")
        smith(visitor, "Hold what you want me to repair")
        // Half worn: half of 100.
        s.run("give Rival diamond_pickaxe[damage=780]", 800)
        visitor.selectHotbarSlot(0)
        val question = smith(visitor, "Smith")!!
        val chat = visitor.chatCount()
        visitor.clickContainerSlot(question, TownScenes.YES)
        s.heard(visitor, chat, "good as new")
        assertEquals(950, s.balance(visitor))
        // Two weeks later nobody paid.
        s.console("femtowns skipdays town Elm 14", "as if 14 days")
        s.console("femtowns info Elm", "not paid, so the town is paused")
        smith(visitor, "I'm closed")
        s.run("eco set Founder 1000", 500)
        val from = founder.chatCount()
        founder.clickContainerSlot(s.press(founder, s.town(founder, "Elm"), "The town's purse", "purse"), 12)
        s.heard(founder, from, "in the purse of Elm")
        Thread.sleep(500)
        assertEquals(700, s.balance(founder), "A Township pays 300 a week")
        println("PASS the smith in his smithy")
    }

    @Test
    fun `a crash never leaves half a Township`() {
        s.server.use { server ->
            s.start()
            s.join("Staff").use { staff -> s.makeStaff("Staff"); s.run("gamerule mob_griefing false"); camp = s.camp(staff, 520, 520) }
            s.join("Founder").use { s.buy(it, camp, "Elm"); s.grow(it, "Elm") }
            Thread.sleep(1000)
            for (step in listOf("grow-paying", "grow-paid")) {
                if (step == "grow-paid") {
                    // Once more from the start, with another camp.
                    s.console("femtowns remove Elm confirm", "is a traveller camp again")
                    s.join("Staff").use { camp = s.camp(it, 900, 520) }
                    s.join("Founder").use { s.buy(it, camp, "Elm"); s.grow(it, "Elm") }
                    Thread.sleep(1000)
                }
                server.javaOptions = listOf("-Dfemtowns.pause-at=$step")
                server.restart()
                val founder = s.join("Founder")
                Thread.sleep(3000)
                val sure = s.untilSureToGrow(founder, "Elm", money = 10_000, to = "Township")
                val from = server.readLog().length
                founder.clickContainerSlot(sure, TownScenes.YES)
                server.awaitLog(Regex("Waiting at '$step'"), Duration.ofSeconds(60), from)
                Thread.sleep(1000)
                server.crash()
                runCatching { founder.close() }
                server.javaOptions = emptyList()
                server.startAgain()
                s.join("Founder").use { back ->
                    s.put("Founder", camp.x + 3, camp.z + 3, 3000)
                    server.awaitLog(Regex("The buildings of Elm are finished"), Duration.ofSeconds(240))
                    s.console("femtowns info Elm", "Stage: 3 ")
                    val money = s.balance(back)
                    println("Killed at '$step': balance=$money")
                    assertTrue(money == 2500 || money == 10_000, "$step: $money")
                    assertTrue("problems=0 " in s.checkBuildings(camp), step)
                }
                Thread.sleep(1000)
            }
            // Killed right after paying for a horse.
            s.join("Rival").use { Thread.sleep(4000); s.run("clear Rival"); s.run("eco set Rival 1000", 2000) }
            server.javaOptions = listOf("-Dfemtowns.pause-at=trade-paid")
            server.restart()
            val rival = s.join("Rival")
            Thread.sleep(3000)
            // The first of the three: 250.
            val sure = s.press(rival, stablehand(rival, "Stable")!!, 12, "Stable")
            val from = server.readLog().length
            rival.clickContainerSlot(sure, TownScenes.YES)
            server.awaitLog(Regex("Waiting at 'trade-paid'"), Duration.ofSeconds(30), from)
            Thread.sleep(500)
            server.crash()
            runCatching { rival.close() }
            server.javaOptions = emptyList()
            server.startAgain()
            s.join("Rival").use { back ->
                s.heard(back, 0, "You forgot your horse last time", 30)
                Thread.sleep(1500)
                assertEquals(1, back.countItems())
                val money = s.balance(back)
                println("Killed after paying for a horse: balance=$money")
                assertTrue(money == 750 || money == 1000, "$money")
            }
            Thread.sleep(1000)
            s.join("Rival").use { back -> Thread.sleep(6000); assertEquals(1, back.countItems(), "Twice") }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
