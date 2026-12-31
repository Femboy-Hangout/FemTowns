package dev.femtowns.plugin.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Milestone 3: buying a camp and running the town, with real Lands and a real economy. */
class TownsIT {
    private val scenes by lazy { TownScenes() }
    private val server get() = scenes.server
    private lateinit var first: TownScenes.Place
    private lateinit var second: TownScenes.Place
    /** In the town, but far from the fire, where only Lands protects it. */
    private val edge get() = first.x + 24

    @Test
    fun `buying a camp and running the town`() {
        val s = scenes
        server.use {
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val rival = s.join("Rival"); val third = s.join("Third")
            val all = listOf(staff, founder, rival, third)
            try {
                s.makeStaff("Staff")
                s.run("lp group default permission set lands.command.* true", 1500)
                first = s.camp(staff, 520, 520)
                second = s.camp(staff, 1032, 520)
                checksFirst(founder)
                buying(founder, rival, first.number)
                atOnce(rival, third, second.number)
                protection(founder, rival)
                helpers(founder, third)
                names(founder)
                staffTools(staff, founder, third)
            } finally { all.forEach { runCatching { it.close() } } }
            Thread.sleep(1500)
            server.restart()
            val again = s.join("Founder"); val other = s.join("Rival"); val boss = s.join("Staff")
            try { afterRestart(again, other, boss) } finally { listOf(again, other, boss).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    private fun counts(name: String) = Regex("owned=\\d+ trusted=\\d+ claimed=\\d+").find(scenes.console("femtowns landtest status $name", "status $name:"))!!.value

    /** Nothing is for sale to someone who's new or poor. */
    private fun checksFirst(founder: FakePlayerClient) {
        scenes.rich("Founder", 499, 15)
        val offer = scenes.talkToLeader(founder, first, "Traveller camp", tap = true)
        // What do I get, the last stage, and back twice.
        val stages = scenes.press(founder, offer, 13, "four stages")
        val items = founder.receivedItemCount()
        val town = scenes.press(founder, stages, 14, "Market Town")
        // Everything about it as its own item, not only in the lore of one icon.
        founder.awaitItemMatching("the upkeep on its own", items) { it.toString().contains("upkeep", ignoreCase = true) && "Costs" !in it.toString() }
        scenes.press(founder, scenes.press(founder, town, 18, "four stages"), 18, "Traveller camp")
        // Money, bread and hours, and no button to go on.
        val check = scenes.press(founder, scenes.talkToLeader(founder, first, "Traveller camp"), TownScenes.BUY, "Buy this camp")
        val dialogs = founder.dialogCount()
        scenes.press(founder, check, 14, "Buy this camp")
        assertEquals(dialogs, founder.dialogCount())
        assertEquals(499, scenes.balance(founder))
        scenes.console("femtowns allow Founder", "without waiting")
        scenes.console("femtowns allow Rival", "without waiting")
        scenes.console("femtowns allow Third", "without waiting")
        scenes.ask(founder, "town abandon", "don't have a town of your own")
    }

    private fun buying(founder: FakePlayerClient, rival: FakePlayerClient, camp: Int) {
        scenes.rich("Founder"); scenes.rich("Rival")
        val before = counts("Founder")
        // The rival leaves the last question open while the founder buys it.
        val late = scenes.untilSure(rival, scenes.talkToLeader(rival, first, "Traveller camp"), "Late")

        // Saying no, and closing it, cost nothing.
        val no = scenes.untilSure(founder, scenes.talkToLeader(founder, first, "Traveller camp"), "Elm Hill")
        var chat = founder.chatCount()
        founder.clickContainerSlot(no, TownScenes.NO)
        scenes.heard(founder, chat, "nothing was paid")
        founder.closeContainer(scenes.untilSure(founder, scenes.talkToLeader(founder, first, "Traveller camp"), "Elm Hill"))
        assertEquals(1000, scenes.balance(founder))

        // The money is gone while the question is open.
        val poor = scenes.untilSure(founder, scenes.talkToLeader(founder, first, "Traveller camp"), "Elm Hill")
        scenes.run("eco set Founder 499")
        chat = founder.chatCount()
        founder.clickContainerSlot(poor, TownScenes.YES)
        scenes.heard(founder, chat, "nothing was paid")
        assertEquals(499, scenes.balance(founder))
        scenes.run("eco set Founder 1000")

        // A double click.
        val sure = scenes.untilSure(founder, scenes.talkToLeader(founder, first, "Traveller camp"), "Elm Hill")
        chat = founder.chatCount()
        val start = System.currentTimeMillis()
        repeat(2) { founder.clickContainerSlot(sure, TownScenes.YES) }
        scenes.heard(founder, chat, "Elm Hill is yours now", 30)
        println("Bought in ${System.currentTimeMillis() - start} ms")
        assertEquals(500, scenes.balance(founder))
        assertEquals(4, founder.countItems(), "The bread that's left")
        assertEquals(before, counts("Founder"), "It uses the founder's own slots")
        scenes.console("femtowns info \"Elm Hill\"", "protected by Lands")

        chat = rival.chatCount()
        rival.clickContainerSlot(late, TownScenes.YES)
        scenes.heard(rival, chat, "isn't for sale anymore")
        assertEquals(1000, scenes.balance(rival))
        assertEquals(20, rival.countItems(), "All their bread")
        scenes.console("femtowns removecamp $camp confirm", "is the town Elm Hill now")
    }

    /** Two players say yes at the same moment. */
    private fun atOnce(rival: FakePlayerClient, third: FakePlayerClient, camp: Int) {
        scenes.rich("Rival"); scenes.rich("Third")
        val screens = listOf(rival to "Oak", third to "Ash").map { (player, name) -> Triple(player, scenes.untilSure(player, scenes.talkToLeader(player, second, "Traveller camp"), name), player.chatCount()) }
        screens.forEach { (player, screen) -> player.clickContainerSlot(screen, TownScenes.YES) }
        Thread.sleep(8000)
        val won = screens.filter { (player, _, since) -> player.chatSince(since).any { "is yours now" in it } }.map { it.first }
        assertEquals(1, won.size, screens.joinToString { (player, _, since) -> "${player.chatSince(since)}" })
        for ((player) in screens) assertEquals(if (player == won.first()) 500 else 1000, scenes.balance(player), player.username)
        // Third has to be free for what comes next, and camp two too.
        scenes.console("femtowns remove ${won.first().username}", "confirm at the end")
        scenes.console("femtowns remove ${won.first().username} confirm", "is a traveller camp again")
        println("Camp $camp went to ${won.first().username}")
    }

    /** Far from the fire only Lands protects it. */
    private fun protection(founder: FakePlayerClient, rival: FakePlayerClient) {
        for (player in listOf(founder, rival)) {
            scenes.run("clear ${player.username}")
            scenes.run("execute in minecraft:overworld run setblock $edge ${TownScenes.FLOOR} ${first.z} minecraft:stone")
            scenes.put(player.username, edge - 2, first.z)
            scenes.run("effect give ${player.username} minecraft:haste infinite 100 true")
            player.breakBlock(edge, TownScenes.FLOOR, first.z, java.time.Duration.ofSeconds(3))
            Thread.sleep(500)
            assertTrue("minecraft:stone" in scenes.console("femtowns landtest block $edge ${TownScenes.FLOOR} ${first.z}", "block $edge"), "${player.username} broke a block")
        }
        // The founder may use things, a stranger may not.
        scenes.run("execute in minecraft:overworld run setblock $edge ${TownScenes.FLOOR} ${first.z} minecraft:chest")
        scenes.put("Rival", edge - 2, first.z); scenes.put("Founder", edge - 2, first.z)
        val since = rival.openedScreenCount(); val mine = founder.openedScreenCount()
        rival.useItemOnBlock(edge, TownScenes.FLOOR, first.z)
        founder.useItemOnBlock(edge, TownScenes.FLOOR, first.z)
        founder.awaitScreenTitleContaining("", mine)
        assertEquals(since, rival.openedScreenCount())
    }

    private fun openTown(player: FakePlayerClient, title: String): OpenedScreen {
        Thread.sleep(600)
        val since = player.openedScreenCount()
        player.sendCommand("town")
        return player.awaitScreenTitleContaining(title, since)
    }

    private fun canOpenChest(player: FakePlayerClient): Boolean {
        scenes.put(player.username, edge - 2, first.z)
        val since = player.openedScreenCount()
        player.useItemOnBlock(edge, TownScenes.FLOOR, first.z)
        Thread.sleep(1500)
        return player.openedScreensSince(since).onEach(player::closeContainer).isNotEmpty()
    }

    private fun helpers(founder: FakePlayerClient, third: FakePlayerClient) {
        scenes.run("clear Third")
        assertTrue(!canOpenChest(third))
        var chat = third.chatCount()
        scenes.ask(founder, "town helper add Third", "They have to accept first")
        scenes.heard(third, chat, "wants you to help in Elm Hill")
        assertTrue(!canOpenChest(third), "An invite isn't enough")
        val invite = scenes.press(third, openTown(third, "Towns"), 13, "Invite: Elm Hill")
        chat = third.chatCount()
        third.clickContainerSlot(invite, 12)
        scenes.heard(third, chat, "You help in Elm Hill now")
        Thread.sleep(1500)
        assertTrue(canOpenChest(third))
        scenes.ask(third, "town abandon", "don't have a town of your own")
        chat = third.chatCount()
        scenes.ask(founder, "town helper remove Third", "isn't a helper anymore")
        scenes.heard(third, chat, "not a helper of Elm Hill anymore")
        assertTrue(!canOpenChest(third), "Still gets in")
    }

    private fun names(founder: FakePlayerClient) {
        // Grow, stages, helpers, name, give up: five in the middle.
        val menu = openTown(founder, "Elm Hill")
        var dialogs = founder.dialogCount()
        founder.clickContainerSlot(menu, 14)
        val window = founder.awaitDialog(dialogs)
        dialogs = founder.dialogCount()
        founder.pressDialogButton(window, "yes", mapOf("text" to "h1tler"))
        val again = founder.awaitDialog(dialogs)
        val chat = founder.chatCount()
        founder.pressDialogButton(again, "yes", mapOf("text" to "Low Town"))
        scenes.heard(founder, chat, "called Low Town now")
        val second = openTown(founder, "Low Town")
        val since = founder.chatCount()
        founder.clickContainerSlot(second, 14)
        scenes.heard(founder, since, "again in 7 day")
    }

    private fun staffTools(staff: FakePlayerClient, founder: FakePlayerClient, third: FakePlayerClient) {
        scenes.ask(third, "femtowns list", "(?i)unknown|incorrect|command")
        scenes.ask(staff, "femtowns list", "Low Town by Founder")
        scenes.ask(staff, "femtowns rename \"Low Town\" Elm", "called Elm now")
        scenes.ask(staff, "femtowns transfer Elm Third", "confirm at the end")
        scenes.ask(staff, "femtowns info Elm", "Founder: Founder")
        val chat = third.chatCount()
        scenes.ask(staff, "femtowns transfer Elm Third confirm", "belongs to Third now")
        scenes.heard(third, chat, "Elm is your town now")
        Thread.sleep(1500)
        assertTrue(canOpenChest(third) && !canOpenChest(founder), "Access didn't move along")
        scenes.ask(staff, "femtowns transfer Elm Founder confirm", "belongs to Founder now")
        scenes.ask(staff, "femtowns repair Elm", "is checked")
        // The staff menu: towns are the first tool in the corner.
        val since = staff.openedScreenCount()
        staff.sendCommand("femtowns menu")
        val towns = scenes.press(staff, staff.awaitScreenTitleContaining("Camps", since), 24, "Staff towns")
        scenes.press(staff, towns, 13, "Elm")
    }

    private fun afterRestart(founder: FakePlayerClient, rival: FakePlayerClient, staff: FakePlayerClient) {
        Thread.sleep(3000)
        assertTrue(canOpenChest(founder), "No access after a restart")
        // The mayor opens the founder's town, and greets others.
        val menu = scenes.talkToLeader(founder, first, "Elm")
        founder.closeContainer(menu)
        val chat = rival.chatCount()
        runCatching { scenes.talkToLeader(rival, first, "nothing") }
        scenes.heard(rival, chat, "Mayor: Welcome to Elm! Founder looks after us")

        // Keeping it, then really giving it up.
        fun leave(): OpenedScreen { val since = founder.openedScreenCount(); founder.sendCommand("town abandon"); return founder.awaitScreenTitleContaining("Give up Elm?", since) }
        Thread.sleep(600)
        var said = founder.chatCount()
        founder.clickContainerSlot(leave(), TownScenes.NO)
        scenes.heard(founder, said, "Elm is still yours")
        Thread.sleep(600)
        val really = scenes.press(founder, leave(), TownScenes.YES, "really sure")
        said = founder.chatCount()
        founder.clickContainerSlot(really, TownScenes.YES)
        scenes.heard(founder, said, "is a traveller camp again")
        assertEquals(500, scenes.balance(founder), "Giving up pays nothing back")
        assertTrue("claimed=0" in counts("Founder"))

        // They have to wait, someone else can buy it: the land is really free.
        scenes.rich("Founder"); scenes.rich("Rival")
        val check = scenes.press(founder, scenes.talkToLeader(founder, first, "Traveller camp"), TownScenes.BUY, "Buy this camp")
        founder.closeContainer(check)
        scenes.console("femtowns allow Rival", "without waiting")
        val sure = scenes.untilSure(rival, scenes.talkToLeader(rival, first, "Traveller camp"), "Elm")
        // Leaving in the middle of it: they have a town and paid, or neither.
        rival.clickContainerSlot(sure, TownScenes.YES)
        Thread.sleep(60)
        rival.close()
        Thread.sleep(6000)
        val list = scenes.ask(staff, "femtowns list", "Towns:|no towns")
        val back = scenes.join("Rival")
        try {
            Thread.sleep(2000)
            val money = scenes.balance(back)
            println("Left while buying: $list, balance $money")
            assertEquals(if ("no towns" in list) 1000 else 500, money)
        } finally { back.close() }
    }
}
