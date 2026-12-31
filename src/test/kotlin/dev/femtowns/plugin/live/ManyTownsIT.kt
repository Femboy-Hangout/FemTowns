package dev.femtowns.plugin.live

import java.util.Properties
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertTrue

/** As many towns as fit on a server: 40. One is bought, the others are written into the database, because buying them all takes a quarter of an hour. */
class ManyTownsIT {
    @Test
    fun `forty towns`() {
        val s = TownScenes()
        s.server.use { server ->
            s.start()
            val last = s.join("Staff").use { staff -> s.makeStaff("Staff"); val camp = s.camp(staff, 520, 520); val free = s.camp(staff, 520, 1032)
                s.join("Founder").use { s.buy(it, camp, "Elm") }
                free
            }
            Thread.sleep(1000)
            server.stopAndAssertClean()
            val file = server.serverDir.resolve("plugins/FemTowns/database").toAbsolutePath()
            org.h2.Driver().connect("jdbc:h2:file:$file", Properties().apply { put("user", "sa"); put("password", "") })!!.use { db ->
                val world = db.createStatement().executeQuery("SELECT world FROM ft_towns").use { it.next(); it.getObject(1, UUID::class.java) }
                for (i in 1..39) {
                    val founder = UUID.nameUUIDFromBytes("OfflinePlayer:Mayor$i".toByteArray())
                    val (x, z) = (520 + i * 256) to (2000 + i % 4 * 256)
                    db.createStatement().use { it.execute("INSERT INTO ft_camps (id, world, x, z, y, made_at) VALUES (${100 + i}, '$world', $x, $z, -60, 1)") }
                    db.createStatement().use { it.execute("INSERT INTO ft_towns (id, camp, world, x, z, founder, founder_name, name, land_name, state, stage, paid, claimed_at, seen_at) " +
                        "VALUES (${100 + i}, ${100 + i}, '$world', $x, $z, '$founder', 'Mayor$i', 'Town $i', 'Mayor${i}_Town', 'ACTIVE', 1, 500, 1, ${System.currentTimeMillis()})") }
                }
            }
            server.startAgain()
            s.console("femtowns list", "Towns: 40")
            val players = ArrayList<FakePlayerClient>()
            try {
                // Their lands are made at the same time, because Lands doesn't have them yet.
                for (i in 1..5) players += s.join("Mayor$i")
                Thread.sleep(15_000)
                for (i in 1..5) s.console("femtowns info \"Town $i\"", "protected by Lands")
                players.forEachIndexed { i, player -> s.town(player, "Town ${i + 1}") }
                // There's no room for one more.
                val late = s.join("Founder2").also(players::add)
                s.rich("Founder2")
                s.console("femtowns allow Founder2", "without waiting")
                val chat = late.chatCount()
                val menu = s.talkToLeader(late, last, "Traveller camp")
                late.clickContainerSlot(menu, TownScenes.BUY)
                Thread.sleep(2000)
                assertTrue("Founder2" !in s.console("femtowns list", "Towns: 40"), late.chatSince(chat).toString())
                if (server.platform == "paper") {
                    Thread.sleep(8000)
                    val from = server.readLog().length
                    s.run("mspt", 1500)
                    val lines = server.readLog().substring(from)
                    val average = Regex("(\\d+(?:\\.\\d+)?)/\\d+(?:\\.\\d+)?/\\d+(?:\\.\\d+)?").find(lines)!!.groupValues[1].toDouble()
                    println("PASS? forty towns and six players: $average ms per tick")
                    assertTrue(average < 30, "A tick takes $average ms with forty towns")
                }
                println("PASS forty towns")
            } finally { players.forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }
}
