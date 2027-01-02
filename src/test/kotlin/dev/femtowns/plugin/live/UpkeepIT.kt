package dev.femtowns.plugin.live

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Weekly upkeep: the purse, a paused town, who hears about it, and clearing the yard after giving up. */
class UpkeepIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place
    private val floor = TownScenes.FLOOR

    @Test
    fun `a town pays every week`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper"); val rival = s.join("Rival")
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                s.run("gamerule mob_griefing false")
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                val invite = s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm")
                val chat = helper.chatCount()
                helper.clickContainerSlot(invite, 12)
                s.heard(helper, chat, "You help in Elm now")
                // Someone's chest stands where the yard comes: nothing is paid until it's empty. Then it makes way.
                s.setBlock(camp.x + 31, floor, camp.z + 31, "chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3}]}")
                val sure = s.untilSureToGrow(founder, "Elm", 5000, "Homestead")
                val refused = founder.chatCount()
                founder.clickContainerSlot(sure, TownScenes.YES)
                s.heard(founder, refused, "something with items in it at ${camp.x + 31} $floor ${camp.z + 31}", 30)
                assertEquals(5000, s.balance(founder))
                assertEquals("minecraft:chest", s.block(camp.x + 31, floor, camp.z + 31))
                s.setBlock(camp.x + 31, floor, camp.z + 31, "air"); s.setBlock(camp.x + 31, floor, camp.z + 31, "chest")
                // Everything is handed in already.
                val title = "Grow to a Homestead"
                val again = s.press(founder, s.press(founder, s.town(founder, "Elm"), title, title), "Start building", "Start building?")
                val grown = founder.chatCount()
                founder.clickContainerSlot(again, TownScenes.YES)
                s.heard(founder, grown, "Elm is a Homestead now", 240)
                assertEquals("minecraft:air", s.block(camp.x + 31, floor, camp.z + 31), "The empty chest is still in the yard")
                filling(founder, helper)
                pausing(founder, rival, staff)
                deciding(founder, staff)
            } finally { listOf(founder, helper, rival, staff).forEach { runCatching { it.close() } } }
            Thread.sleep(1500)
            server.restart()
            val staff2 = s.join("Staff"); val founder2 = s.join("Founder"); val rival2 = s.join("Rival")
            try {
                Thread.sleep(3000)
                changingYourMind(founder2, rival2)
                clearing(rival2, staff2)
            } finally { listOf(founder2, rival2, staff2).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    private fun purse(player: FakePlayerClient, name: String = "Elm") = s.press(player, s.town(player, name), "The town's purse", "purse")

    private fun state(name: String = "Elm") = s.console("femtowns info $name", "Upkeep:").substringAfter("Upkeep:").trim()

    private fun skip(days: Int) = s.console("femtowns skipdays town Elm $days", "as if $days days")

    private fun filling(founder: FakePlayerClient, helper: FakePlayerClient) {
        assertEquals("paid for 7 more day(s) In the purse: 0", state())
        val money = s.balance(founder)
        var chat = founder.chatCount()
        val page = purse(founder)
        repeat(2) { founder.clickContainerSlot(page, 12) }
        s.heard(founder, chat, "paid for 14 more day")
        Thread.sleep(1500)
        assertEquals(money - 150, s.balance(founder), "Paid twice")
        // Both fill it up at the same moment: it only fits once.
        s.run("eco set Helper 1000")
        val one = purse(founder); val two = purse(helper)
        chat = founder.chatCount()
        val other = helper.chatCount()
        founder.clickContainerSlot(one, 14); helper.clickContainerSlot(two, 14)
        Thread.sleep(3000)
        val said = founder.chatSince(chat) + helper.chatSince(other)
        assertEquals(1, said.count { "in the purse of Elm" in it }, "$said")
        assertEquals(1, said.count { "nothing was paid" in it || "putting money in right now" in it }, "$said")
        assertEquals(money - 150 + 1000 - 450, s.balance(founder) + s.balance(helper))
        assertEquals("paid for 35 more day(s) In the purse: 600", state())
        // Full: only the green button is left, and that does nothing.
        s.press(founder, purse(founder), 13, "purse")
        println("PASS the purse")
    }

    private fun pausing(founder: FakePlayerClient, rival: FakePlayerClient, staff: FakePlayerClient) {
        skip(3)
        // Repairing builds everything again, but it's not a new week.
        val from = s.server.readLog().length
        s.server.sendConsoleCommand("femtowns repair Elm")
        s.server.awaitLog(Regex("The buildings of Elm are finished"), Duration.ofSeconds(90), from)
        assertEquals("paid for 32 more day(s) In the purse: 600", state())
        for (left in listOf(450, 300, 150, 0)) {
            skip(if (left == 450) 5 else 7)
            Thread.sleep(500)
            assertTrue(state().endsWith("In the purse: $left"), state())
        }
        assertTrue(founder.chatSince(0).none { "is paused" in it }, "Too early")
        var chat = founder.chatCount()
        skip(7)
        s.heard(founder, chat, "Elm is paused, because its purse can't pay")
        assertTrue("the town is paused (0 week(s))" in state(), state())
        // It's still protected, and the founder can still build.
        for ((player, wanted) in listOf(rival to "minecraft:dirt", founder to "minecraft:air")) {
            s.run("effect give ${player.username} minecraft:haste infinite 100 true")
            s.setBlock(camp.x + 20, floor, camp.z + 20, "dirt")
            s.put(player.username, camp.x + 20, camp.z + 18)
            player.breakBlock(camp.x + 20, floor, camp.z + 20)
            Thread.sleep(500)
            assertEquals(wanted, s.block(camp.x + 20, floor, camp.z + 20), player.username)
        }
        chat = founder.chatCount()
        skip(7)
        s.heard(founder, chat, "That's 1 week.* without upkeep")
        val staffChat = staff.chatCount()
        val rivalChat = rival.chatCount()
        val log = s.server.readLog().length
        skip(20)
        Thread.sleep(1500)
        assertTrue(staff.chatSince(staffChat).none { "Someone has to decide" in it }, "Staff hear it too early")
        chat = founder.chatCount()
        skip(1)
        s.heard(staff, staffChat, "Elm didn't pay its upkeep for 4 weeks")
        s.heard(staff, staffChat, "Founder: Founder")
        s.heard(staff, staffChat, "/femtowns menu")
        s.heard(founder, chat, "staff will decide")
        assertTrue("Elm didn't pay its upkeep for 4 weeks" in s.server.readLog().substring(log), "Not in the console")
        // The next look at the clock says nothing new, and players never hear it.
        Thread.sleep(62_000)
        assertEquals(1, staff.chatSince(staffChat).count { "Someone has to decide" in it }, "Staff hear it all the time")
        assertTrue((rival.chatSince(rivalChat) + founder.chatSince(chat)).none { "Someone has to decide" in it })
        println("PASS paused, and staff know")
    }

    private fun deciding(founder: FakePlayerClient, staff: FakePlayerClient) {
        s.console("femtowns list", "Elm by Founder.*4 weeks without upkeep")
        val since = staff.openedScreenCount()
        staff.sendCommand("femtowns menu")
        val towns = s.press(staff, staff.awaitScreenTitleContaining("Camps", since), 24, "Staff towns")
        // Seven buttons, and deciding is the first. Then four.
        val decide = s.press(staff, s.press(staff, towns, 13, "Elm"), 10, "Decide about the upkeep")
        var chat = staff.chatCount()
        staff.clickContainerSlot(decide, 11)
        s.heard(staff, chat, "again in 4 weeks")
        s.console("femtowns list", "Elm by Founder, stage 2")
        chat = staff.chatCount()
        skip(27)
        Thread.sleep(1000)
        assertTrue(staff.chatSince(chat).none { "Someone has to decide" in it }, "They wanted to wait")
        skip(1)
        s.heard(staff, chat, "didn't pay its upkeep for 8 weeks")
        s.console("femtowns wait Elm", "again in 4 weeks")
        s.console("femtowns wait Elm", "nothing to decide")
        // No debt: one week, and it goes on.
        val money = s.balance(founder)
        chat = founder.chatCount()
        founder.clickContainerSlot(purse(founder), 12)
        s.heard(founder, chat, "paid for 7 more day")
        assertEquals(money - 150, s.balance(founder))
        assertEquals("paid for 7 more day(s) In the purse: 0", state())
        println("PASS staff decide, and the town goes on")
    }

    private fun giveUp(player: FakePlayerClient, name: String, choice: Int) {
        Thread.sleep(600)
        val since = player.openedScreenCount()
        player.sendCommand("town abandon")
        val sure = s.press(player, player.awaitScreenTitleContaining("Give up $name?", since), choice, "Give up $name?")
        val really = s.press(player, sure, TownScenes.YES, "really sure")
        val chat = player.chatCount()
        player.clickContainerSlot(really, TownScenes.YES)
        s.heard(player, chat, "is a traveller camp again")
        if (choice == 14) s.heard(player, chat, "gets cleared in 3 days")
    }

    private fun changingYourMind(founder: FakePlayerClient, rival: FakePlayerClient) {
        val (x, z) = camp.x + 22 to camp.z + 22
        s.setBlock(x, floor, z, "barrel{Items:[{Slot:0b,id:\"minecraft:emerald\",count:5}]}")
        giveUp(founder, "Elm", 14)
        // The helper wasn't here, and hears it later.
        s.join("Helper").use { helper -> s.heard(helper, 0, "The town you helped at ${camp.x}, ${camp.z} was given up, and its yard gets cleared in 3 day", 70) }
        // Nobody can buy it now: there's no button to go on with.
        s.rich("Rival", 3500); s.console("femtowns allow Rival", "without waiting")
        val page = s.press(rival, s.talkToLeader(rival, camp, "Traveller camp"), TownScenes.BUY, "Buy this camp")
        val dialogs = rival.dialogCount()
        rival.clickContainerSlot(page, TownScenes.BUY)
        Thread.sleep(1500)
        assertEquals(dialogs, rival.dialogCount(), "It's for sale while its yard gets cleared")
        rival.closeContainer(page)
        s.console("femtowns skipdays camp ${camp.number} 2", "as if 2 days")
        // Four buttons, and the last one is for this.
        val stop = s.press(founder, s.town(founder, "You don't have a town"), 14, "Don't clear the yard?")
        val chat = founder.chatCount()
        founder.clickContainerSlot(stop, TownScenes.YES)
        s.heard(founder, chat, "The yard stays the way it is")
        s.console("femtowns skipdays camp ${camp.number} 9", "no yard that's going to be cleared")
        assertEquals("minecraft:barrel", s.block(x, floor, z))
        println("PASS changing your mind")
    }

    private fun clearing(rival: FakePlayerClient, staff: FakePlayerClient) {
        s.buy(rival, camp, "Oak", money = 3500)
        assertEquals(500, s.balance(rival))
        assertEquals("paid for 7 more day(s) In the purse: 0", state("Oak"), "A week is part of the price")
        fun at(dx: Int, y: Int, dz: Int, block: String) = s.setBlock(camp.x + dx, y, camp.z + dz, block)
        fun fill(from: String, to: String, block: String) = s.run("execute in minecraft:overworld run fill $from $to minecraft:$block", 500)
        val (x1, z1) = camp.x + 17 to camp.z + 17
        val (x2, z2) = camp.x + 32 to camp.z + 32
        val diamonds = "{Items:[{Slot:0b,id:\"minecraft:diamond\",count:9}]}"
        // A cellar down to the bedrock with things in it, a house with a tower, and water.
        fill("${x1 + 1} -63 ${z1 + 1}", "${x1 + 6} -61 ${z1 + 6}", "air")
        at(19, -63, 19, "chest$diamonds"); at(20, -63, 19, "hopper$diamonds"); at(19, -63, 21, "trapped_chest$diamonds")
        fill("${x1 + 8} $floor $z1", "${x2 - 1} ${floor + 5} ${z1 + 7}", "oak_planks hollow")
        fill("$x2 $floor $z2", "$x2 ${floor + 60} $z2", "cobblestone")
        at(26, floor + 1, 19, "furnace$diamonds"); at(27, floor + 1, 19, "shulker_box$diamonds"); at(28, floor + 1, 19, "red_bed[part=head,facing=north]")
        at(20, floor, 28, "water"); at(24, floor + 1, 30, "sand")
        val before = "execute in minecraft:overworld run summon minecraft:"
        s.run("$before${"chest_minecart"} ${camp.x + 21} -62 ${camp.z + 21} $diamonds")
        s.run("$before${"armor_stand"} ${camp.x + 27} ${floor + 1} ${camp.z + 21}")
        s.run("$before${"item_frame"} ${camp.x + 28} ${floor + 2} ${camp.z + 23} {Facing:2b,Item:{id:\"minecraft:diamond\",count:1}}")
        s.run("$before${"item"} ${camp.x + 22} -62 ${camp.z + 22} $ {Item:{id:\"minecraft:diamond\",count:2}}".replace(" $ ", " "))
        s.run("$before${"cow"} ${camp.x + 22} -62 ${camp.z + 20} {CustomName:\"Bella\",PersistenceRequired:1b}")
        giveUp(rival, "Oak", 14)
        s.console("femtowns skipdays camp ${camp.number} 2", "as if 2 days")
        Thread.sleep(1500)
        assertEquals("minecraft:chest", s.block(camp.x + 19, -63, camp.z + 19), "Cleared too early")
        // Someone sits in the cellar.
        s.run("execute in minecraft:overworld run tp Rival ${camp.x + 20}.5 -63 ${camp.z + 22}.5", 1500)
        val from = s.server.readLog().length
        val deaths = rival.deathCount()
        s.server.sendConsoleCommand("femtowns skipdays camp ${camp.number} 1")
        val log = s.server.awaitLog(Regex("yards of camp ${camp.number} are cleared"), Duration.ofSeconds(90), from).substring(from)
        println("PASS " + log.lines().first { "are cleared" in it }.substringAfter("INFO]: "))
        Thread.sleep(1500)

        fun there(what: String) = "pass" in s.ask(staff, "execute in minecraft:overworld if entity $what", "execute.conditional")
        s.put("Staff", camp.x + 3, camp.z + 3)
        val yard = "x=$x1,y=-64,z=$z1,dx=15,dy=200,dz=15"
        assertTrue(there("@e[type=cow,name=Bella,x=${camp.x},y=$floor,z=${camp.z},distance=..12]"), "The cow isn't at the fire")
        assertTrue(there("@a[name=Rival,x=${camp.x},y=$floor,z=${camp.z},distance=..12]"), "Rival isn't at the fire")
        assertEquals(deaths, rival.deathCount())
        for (type in listOf("item", "chest_minecart", "armor_stand", "item_frame", "cow")) assertTrue(!there("@e[type=$type,$yard]"), "There's still a $type")
        assertTrue(!there("@e[type=item,x=$x1,y=-64,z=$z1,distance=..40,nbt={Item:{id:\"minecraft:diamond\"}}]"), "Diamonds fell out of something")
        // Turning each layer into something else says how many blocks were right.
        fun count(y1: Int, y2: Int, kind: String) = Regex("filled ([\\d,]+)").find(s.console("execute in minecraft:overworld run fill $x1 $y1 $z1 $x2 $y2 $z2 minecraft:glass replace minecraft:$kind", "filled|No blocks"))?.groupValues?.get(1)?.replace(",", "")?.toInt() ?: 0
        assertEquals(listOf(256, 512, 256, 256 * 70), listOf(count(-64, -64, "bedrock"), count(-63, -62, "dirt"), count(-61, -61, "grass_block"), count(floor, floor + 69, "air")), "Not the way it was")
        // Counting made it all glass, and posts only go on the ground that was there.
        fill("$x1 -64 $z1", "$x2 -64 $z2", "bedrock"); fill("$x1 -63 $z1", "$x2 -62 $z2", "dirt"); fill("$x1 -61 $z1", "$x2 -61 $z2", "grass_block")
        fill("$x1 $floor $z1", "$x2 ${floor + 69} $z2", "air")
        s.buy(rival, camp, "Ash", money = 3500)
        Thread.sleep(3000)
        for ((dx, dz) in listOf(17 to 17, 32 to 32)) assertTrue(s.hasPost(camp, dx, dz), "No post at $dx $dz for the next founder")
        // Nothing around it changed.
        s.server.sendConsoleCommand("femtowns buildtest ${camp.number} plains")
        assertTrue("problems=0 " in s.server.awaitLog(Regex("buildtest ${camp.number} (done|failed)"), Duration.ofSeconds(90), from).substringAfterLast("buildtest ${camp.number} done"), "The houses changed")
        println("PASS the yard is cleared")
    }
}
