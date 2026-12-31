package dev.femtowns.plugin.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `%femtowns_...%` with the real PlaceholderAPI, and `/femtowns setstage`, which gets a town to the top without paying. */
class PlaceholdersIT {
    private val s by lazy { TownScenes(morePlugins = listOf("PlaceholderAPI")) }

    /** With something around it, because an empty answer is an answer too. */
    private fun parse(player: String, name: String): String =
        s.console("papi parse $player <$name:%femtowns_$name%>", "<$name:").substringAfter("<$name:").substringBeforeLast('>')

    @Test
    fun `placeholders and setstage`() {
        s.server.use { server ->
            s.start()
            val staff = s.join("Staff"); val founder = s.join("Founder"); val helper = s.join("Helper")
            try {
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                val camp = s.camp(staff, 520, 520)
                for ((name, value) in listOf("has_town" to "false", "town" to "", "stage" to "", "role" to "", "here" to "", "total" to "0")) assertEquals(value, parse("Founder", name), name)
                s.buy(founder, camp, "Elm Hill")
                s.ask(founder, "town helper add Helper", "They have to accept first")
                helper.clickContainerSlot(s.press(helper, s.town(helper, "Towns"), 13, "Invite: Elm Hill"), 12)
                Thread.sleep(1500)
                s.run("clear Founder"); s.run("eco set Founder 70", 500)

                s.console("femtowns setstage \"Elm Hill\" 1 confirm", "Integer must not be less|less than 2")
                s.console("femtowns setstage \"Elm Hill\" 4", "without anyone paying")
                // Full chests where the first and the last buildings come, and not only at the last ones.
                for ((dx, dz) in listOf(-8 to 24, -25 to 25)) {
                    val (x, z) = camp.x + dx to camp.z + dz
                    s.put("Staff", x, z - 3)
                    s.setBlock(x, TownScenes.FLOOR, z, "chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3}]}")
                    s.console("femtowns setstage \"Elm Hill\" 4 confirm", "$x,? -60,? $z")
                    assertEquals("minecraft:chest", s.block(x, TownScenes.FLOOR, z))
                    s.setBlock(x, TownScenes.FLOOR, z, "air")
                }
                s.put("Staff", camp.x + 400, camp.z)
                val chat = founder.chatCount()
                s.console("femtowns setstage \"Elm Hill\" 4 confirm", "is growing to a Market Town now")
                s.heard(founder, chat, "Elm Hill is a Market Town now", 300)
                s.console("femtowns setstage \"Elm Hill\" 3 confirm", "can only go up")
                assertEquals(70, s.balance(founder))
                s.console("femtowns info \"Elm Hill\"", "Paid so far: 30,500")
                assertTrue("problems=0 " in s.checkBuildings(camp), "Something's wrong with the buildings")
                println("PASS setstage")

                s.put("Founder", camp.x + 3, camp.z + 3); s.put("Staff", camp.x + 400, camp.z)
                val town = mapOf("town" to "Elm Hill", "founder" to "Founder", "stage" to "Market Town", "stage_number" to "4", "helpers" to "1", "paused" to "false", "has_town" to "true", "total" to "1")
                for (player in listOf("Founder", "Helper")) for ((name, value) in town) assertEquals(value, parse(player, name), "$player $name")
                assertEquals(listOf("founder", "helper", ""), listOf("Founder", "Helper", "Staff").map { parse(it, "role") })
                assertEquals(listOf("Elm Hill", "Founder", "Market Town"), listOf("here", "here_founder", "here_stage").map { parse("Founder", it) })
                assertEquals(listOf("", ""), listOf("here", "town").map { parse("Staff", it) })
                assertEquals("%femtowns_nonsense%", parse("Founder", "nonsense"))
                println("PASS placeholders")
            } finally { listOf(staff, founder, helper).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
