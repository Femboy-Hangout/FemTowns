package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Growing a town to a Homestead: handing in with two players, paying, the buildings, the yard, and taking it over later. */
class UpgradesIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place
    private val floor = TownScenes.FLOOR

    @Test
    fun `growing to a Homestead`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                val invite = s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm")
                val chat = helper.chatCount()
                helper.clickContainerSlot(invite, 12)
                s.heard(helper, chat, "You help in Elm now")
                for (player in listOf(founder, helper, rival)) s.run("effect give ${player.username} minecraft:haste infinite 100 true")
                assertEquals("can't build here yet", refused(founder, 20, 20))

                handingIn(founder, helper)
                paying(founder)
                assertTrue("problems=0 " in check(), "Something's wrong with the buildings")
                colour(founder)
                yard(founder, helper, rival)
                edges()
            } finally { listOf(staff, founder, helper, rival).forEach { runCatching { it.close() } } }
            Thread.sleep(1500)
            server.restart()
            val again = s.join("Founder"); val buyer = s.join("Rival")
            try {
                Thread.sleep(3000)
                for (player in listOf(again, buyer)) s.run("effect give ${player.username} minecraft:haste infinite 100 true")
                assertEquals(null, refused(again, 20, 20), "No yard after a restart")
                assertEquals("only build in the yard", refused(again, 16, 20))
                takingOver(buyer, again)
            } finally { listOf(again, buyer).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    /** Null when they could break a block there, [dx] and [dz] from the fire. Otherwise what they're told. */
    private fun refused(player: FakePlayerClient, dx: Int, dz: Int): String? {
        val (x, z) = camp.x + dx to camp.z + dz
        s.run("clear ${player.username}")
        s.setBlock(x, floor, z, "dirt")
        s.put(player.username, x, z - 2)
        val chat = player.chatCount()
        player.breakBlock(x, floor, z)
        Thread.sleep(400)
        val gone = s.block(x, floor, z) == "minecraft:air"
        // Lands can answer before we do.
        val told = listOf("can't build here yet", "only build in the yard", "Only its founder and helpers", "not allowed to break").firstOrNull { text -> player.chatSince(chat).any { text in it } }
        assertTrue(gone != (told != null), "${player.username} at $dx $dz: gone=$gone, ${player.chatSince(chat)}")
        // The message comes once every two seconds.
        Thread.sleep(1800)
        return told
    }

    private fun grow(player: FakePlayerClient) = s.press(player, s.town(player, "Elm"), if (player.username == "Helper") 12 else 11, "Grow to a Homestead")

    private fun handingIn(founder: FakePlayerClient, helper: FakePlayerClient) {
        // Two kinds of wood, some with a name that don't count, and more stone than it takes.
        s.run("clear Founder"); s.run("clear Helper")
        s.run("give Founder oak_log 128"); s.run("give Founder birch_log 32"); s.run("give Founder cobblestone 150")
        s.run("give Founder oak_log[custom_name='\"Keep\"'] 5")
        s.run("give Helper spruce_log 150", 1000)
        var page = grow(founder)
        page = s.press(founder, page, 13, "Grow to a Homestead")
        // 160 of 256 now, and the helper has 150. Both at once with the stone.
        val help = grow(helper)
        helper.clickContainerSlot(help, 12)
        page = s.press(founder, page, 14, "Grow to a Homestead")
        Thread.sleep(1500)
        assertEquals(22 + 5, founder.countItems(), "What the founder keeps")
        assertEquals(150 - 96, helper.countItems(), "What the helper keeps")
        // Nothing more to take.
        s.run("give Founder oak_log 10", 500)
        s.press(founder, grow(founder), 13, "Grow to a Homestead")
        Thread.sleep(500)
        assertEquals(22 + 5 + 10, founder.countItems())
    }

    private fun paying(founder: FakePlayerClient) {
        // Not enough money: five buttons, and the last one is the money.
        s.run("eco set Founder 2499")
        s.press(founder, grow(founder), 15, "Grow to a Homestead")
        assertEquals(2499, s.balance(founder))
        s.run("eco set Founder 5000")

        fun sure() = s.press(founder, grow(founder), 15, "Start building?")
        // Someone's chest stands where the farm comes.
        val chest = camp.x + 20 to camp.z + 8
        s.setBlock(chest.first, floor, chest.second, "chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3}]}")
        val refused = founder.chatCount()
        founder.clickContainerSlot(sure(), TownScenes.YES)
        s.heard(founder, refused, "something with items in it at ${chest.first} $floor ${chest.second}", 30)
        assertEquals(5000, s.balance(founder))
        assertEquals("minecraft:chest", s.block(chest.first, floor, chest.second))
        s.setBlock(chest.first, floor, chest.second, "air")

        var chat = founder.chatCount()
        founder.clickContainerSlot(sure(), TownScenes.NO)
        s.heard(founder, chat, "Nothing was paid")
        val yes = sure()
        chat = founder.chatCount()
        val start = System.currentTimeMillis()
        repeat(2) { founder.clickContainerSlot(yes, TownScenes.YES) }
        s.heard(founder, chat, "Elm is growing", 30)
        assertEquals(2500, s.balance(founder))
        s.console("femtowns remove Elm confirm", "busy building in this town")
        s.heard(founder, chat, "Elm is a Homestead now", 180)
        println("PASS built in ${(System.currentTimeMillis() - start) / 1000} s")
        assertEquals(2500, s.balance(founder), "Paid twice")
    }

    private fun check(): String {
        val from = s.server.readLog().length
        s.server.sendConsoleCommand("femtowns buildtest ${camp.number} plains")
        val log = s.server.awaitLog(Regex("buildtest ${camp.number} (done|failed)"), Duration.ofSeconds(90), from).substring(from).lines().filter { "buildtest ${camp.number}" in it }
        println(log.joinToString("\n") { "PASS? " + it.substringAfter("buildtest ") })
        return log.last()
    }

    private fun colour(founder: FakePlayerClient) {
        val colours = s.press(founder, s.town(founder, "Elm"), "The town's colour", "colour")
        val chat = founder.chatCount()
        founder.clickContainerSlot(colours, 10 + org.bukkit.DyeColor.RED.ordinal.let { if (it < 7) it else if (it < 14) it + 2 else it - 14 + 20 })
        s.heard(founder, chat, "has its new colour", 180)
        assertTrue("problems=0 " in check(), "Not everything changed colour")
    }

    private fun yard(founder: FakePlayerClient, helper: FakePlayerClient, rival: FakePlayerClient) {
        for ((dx, dz) in listOf(17 to 17, 32 to 32)) for (player in listOf(founder, helper)) assertEquals(null, refused(player, dx, dz), "${player.username} at $dx $dz")
        for ((dx, dz) in listOf(16 to 20, 20 to 16, 33 to 20, 20 to 33)) assertEquals("only build in the yard", refused(founder, dx, dz), "$dx $dz")
        assertEquals("only build in the yard", refused(helper, 16, 20))
        assertTrue(refused(rival, 20, 20) != null)
        // Putting something down, in the yard and next to it.
        for ((dx, wanted) in listOf(20 to "minecraft:stone", 16 to "minecraft:air")) {
            s.run("clear Founder"); s.run("give Founder stone 4", 500)
            s.setBlock(camp.x + dx, floor, camp.z + 24, "air")
            s.put("Founder", camp.x + dx, camp.z + 22)
            founder.selectHotbarSlot(0)
            founder.useItemOnBlock(camp.x + dx, floor - 1, camp.z + 24)
            Thread.sleep(600)
            assertEquals(wanted, s.block(camp.x + dx, floor, camp.z + 24), "Placing at $dx")
        }
    }

    /** Water runs inside a yard, but not in or out. A piston can't push over the edge. */
    private fun edges() {
        val z = camp.z + 26
        fun at(dx: Int, y: Int = floor + 5) = s.block(camp.x + dx, y, z)
        // Up in the air on a stone floor, so nothing else is in the way. Wide, because water runs to the nearest edge.
        s.run("execute in minecraft:overworld run fill ${camp.x + 20} ${floor + 4} ${z - 9} ${camp.x + 44} ${floor + 4} ${z + 9} minecraft:stone", 500)
        s.setBlock(camp.x + 30, floor + 5, z, "water")
        Thread.sleep(3000)
        assertEquals(listOf("minecraft:water", "minecraft:water", "minecraft:air"), listOf(at(29), at(32), at(33)), "Out of the yard")
        s.run("execute in minecraft:overworld run fill ${camp.x + 24} ${floor + 5} ${z - 8} ${camp.x + 40} ${floor + 5} ${z + 8} minecraft:air", 500)
        s.setBlock(camp.x + 35, floor + 5, z, "water")
        Thread.sleep(3000)
        assertEquals("minecraft:air", at(32), "Into the yard")
        s.run("execute in minecraft:overworld run fill ${camp.x + 24} ${floor + 5} ${z - 8} ${camp.x + 42} ${floor + 5} ${z + 8} minecraft:air", 500)
        for ((dx, moves) in listOf(28 to true, 31 to false)) {
            s.setBlock(camp.x + dx, floor + 5, z, "piston[facing=east]")
            s.setBlock(camp.x + dx + 1, floor + 5, z, "stone")
            s.setBlock(camp.x + dx - 1, floor + 5, z, "redstone_block")
            Thread.sleep(800)
            assertEquals(if (moves) "minecraft:stone" else "minecraft:air", at(dx + 2), "A piston at $dx")
            for (x in dx - 1..dx + 2) s.setBlock(camp.x + x, floor + 5, z, "air")
        }
        println("PASS the yard's edges")
    }

    /** The houses stay when it's given up, and the next founder pays for them. */
    private fun takingOver(rival: FakePlayerClient, founder: FakePlayerClient) {
        s.console("femtowns remove Elm confirm", "is a traveller camp again")
        Thread.sleep(1000)
        s.buy(rival, camp, "Oak", money = 3500)
        assertEquals(500, s.balance(rival))
        Thread.sleep(1500)
        assertEquals(null, refused(rival, 20, 20))
        assertTrue(refused(founder, 20, 20) != null)
        assertTrue("problems=0 " in check(), "The houses changed")
    }
}
