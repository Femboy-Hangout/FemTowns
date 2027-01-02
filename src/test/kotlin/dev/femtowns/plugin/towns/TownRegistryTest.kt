package dev.femtowns.plugin.towns

import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.storage.Database
import dev.femtowns.plugin.workers.Worker
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TownRegistryTest {
    @TempDir
    lateinit var folder: File
    private val world = UUID(1, 1)
    private val alex = UUID(0, 1)
    private val robin = UUID(0, 2)

    private fun <T> open(worlds: Set<UUID> = setOf(world), use: (TownRegistry) -> T): T = Database(folder).use { use(TownRegistry(it, worlds::contains)) }

    private fun TownRegistry.ask(camp: Int, player: UUID = alex, name: String = "Elm", most: Int = 40, perPlayer: Int = 1, newPerDay: Int = 0, today: Long = 0) =
        reserve(most, newPerDay, today, perPlayer, camp, world, 100, 200, player, "Alex", name, "Alex_Town")

    private fun TownRegistry.buy(camp: Int, player: UUID = alex, name: String = "Elm"): Town {
        val town = assertNotNull(ask(camp, player, name).first)
        begin(town).get()
        change(town.id) { it.copy(land = "LAND", state = Town.State.PAYING) }.get()
        return assertNotNull(change(town.id) { it.copy(state = Town.State.ACTIVE, paid = 500) }.get())
    }

    @Test
    fun `a bought town is the same after a restart`() {
        val bought = open { towns ->
            val town = towns.buy(7)
            towns.change(town.id) { it.copy(helpers = listOf(Town.Helper(robin, "Robin"), Town.Helper(UUID(0, 3), "Sam", accepted = true))) }.get()!!
        }
        open { towns ->
            assertEquals(bought, towns.get(bought.id))
            assertEquals(bought, towns.atCamp(7))
            assertEquals(listOf(bought), towns.invitesOf(robin))
            assertEquals(emptyList(), towns.helpedBy(robin))
        }
    }

    @Test
    fun `workers are the same after a restart, and leave with the town`() {
        val workers = mapOf(1 to Worker(Worker.Kind.MASON, "minecraft:cobblestone", mapOf("minecraft:cobblestone" to 12), 5_000), 2 to Worker(Worker.Kind.FISHER, "minecraft:cod", since = 7_000, changedAt = 6_000))
        val town = open { towns -> towns.change(towns.buy(7).id) { it.copy(workers = workers) }.get()!! }
        open { towns ->
            assertEquals(town, towns.get(town.id))
            towns.change(town.id) { it.copy(state = Town.State.GONE) }.get()
        }
        Database(folder).use { database ->
            assertEquals(0, database.run { db -> db.createStatement().use { statement -> statement.executeQuery("SELECT COUNT(*) FROM ft_workers").use { it.next(); it.getInt(1) } } }.get())
        }
    }

    @Test
    fun `what's saved along with a change is undone with it`() = open { towns ->
        val town = towns.buy(7)
        assertTrue(towns.change(town.id, also = { error("full disk") }) { it.copy(paid = 9) }.isCompletedExceptionallyAfterWaiting())
        assertEquals(500, towns.get(town.id)?.paid)
    }

    private fun java.util.concurrent.CompletableFuture<*>.isCompletedExceptionallyAfterWaiting() = runCatching { get() }.isFailure

    @Test
    fun `growing is the same after a restart`() {
        val paying = open { towns ->
            val town = towns.buy(7)
            towns.change(town.id) { it.copy(given = mapOf("logs" to 12, "cobblestone" to 64)) }.get()
            towns.change(town.id) { it.copy(growing = Town.Growing(Town.Growing.Step.PAYING, 2, 2500)) }.get()!!
        }
        open { towns ->
            assertEquals(paying, towns.get(paying.id), "It's still a normal town while it grows")
            assertEquals(emptyList(), towns.unfinished(), "Or the next start would clean the town up")
            towns.change(paying.id) { it.copy(stage = 2, given = emptyMap(), growing = null) }.get()
        }
        open { towns -> assertEquals(paying.copy(stage = 2, given = emptyMap(), growing = null), towns.get(paying.id)) }
    }

    @Test
    fun `the purse is the same after a restart`() {
        val saved = open { towns ->
            val town = towns.buy(7)
            towns.change(town.id) { it.copy(stage = 2, upkeep = Upkeep(Instant.ofEpochMilli(5_000_000), purse = 450, paused = true), filling = 150, weeksTold = 3, staffWait = 77) }.get()!!
        }
        open { towns -> assertEquals(saved, towns.get(saved.id)) }
    }

    @Test
    fun `a town from before growing existed still works`() {
        Database(folder, Database.UPGRADES.take(2)).use { old -> old.run { db ->
            db.prepareStatement("INSERT INTO ft_towns (id, camp, world, x, z, founder, founder_name, name, land_name, land, state, stage, paid, claimed_at, seen_at) VALUES (1, 7, ?, 100, 200, ?, 'Alex', 'Elm', 'Alex_Town', 'LAND', 'ACTIVE', 1, 500, 5, 6)").use {
                it.setObject(1, world); it.setObject(2, alex); it.executeUpdate()
            }
        }.get() }
        open { towns ->
            val town = assertNotNull(towns.get(1))
            assertEquals(Town(1, 7, world, 100, 200, alex, "Alex", "Elm", "Alex_Town", "LAND", Town.State.ACTIVE, 1, 500, 5, null, 6), town)
            assertEquals(2, towns.change(1) { it.copy(stage = 2) }.get()?.stage)
        }
    }

    @Test
    fun `finds the town of a block`() = open { towns ->
        val town = towns.buy(7)
        // The fire is at 100, 200: chunk 6, 12, so the land goes from 64 to 143 and from 160 to 239.
        for ((x, z) in listOf(64 to 160, 143 to 239)) assertEquals(town, towns.at(world, x, z))
        for ((x, z) in listOf(63 to 160, 144 to 200, 100 to 240)) assertNull(towns.at(world, x, z))
        towns.change(town.id) { it.copy(state = Town.State.GONE) }.get()
        assertNull(towns.at(world, 100, 200))
    }

    @Test
    fun `stopping at every step leaves something the next start can end`() {
        for (state in listOf(Town.State.CLAIMING, Town.State.PAYING, Town.State.LEAVING)) {
            val id = open { towns ->
                val town = towns.ask(7).first!!
                towns.begin(town).get()
                if (state != Town.State.CLAIMING) towns.change(town.id) { it.copy(state = state) }.get()
                town.id
            }
            open { towns ->
                assertEquals(listOf(state), towns.unfinished().map { it.state })
                assertNull(towns.get(id), "Half a town isn't one")
                assertEquals(TownRegistry.Refused.TAKEN, towns.ask(7, robin, "Other").second)
                towns.change(id) { it.copy(state = Town.State.GONE) }.get()
            }
            open { towns ->
                assertEquals(emptyList(), towns.unfinished())
                assertNull(towns.atCamp(7), "It has to be a camp again")
            }
        }
    }

    @Test
    fun `refuses what can't be`() = open { towns ->
        towns.buy(1)
        assertEquals(TownRegistry.Refused.TAKEN, towns.ask(1, robin, "Oak").second)
        assertEquals(TownRegistry.Refused.HAS_TOWN, towns.ask(2, alex, "Oak").second)
        assertEquals(TownRegistry.Refused.NAME_TAKEN, towns.ask(2, robin, "ELM").second)
        assertEquals(TownRegistry.Refused.FULL, towns.ask(2, robin, "Oak", most = 1).second)
        assertNotNull(towns.ask(2, robin, "Oak").first)
        Unit
    }

    @Test
    fun `only so many new ones a day, also after giving up and a restart`() {
        val today = System.currentTimeMillis()
        open { towns ->
            // Never paid for, so it doesn't count once it's gone.
            val failed = towns.ask(9, UUID(0, 9), "Ash").first!!
            towns.begin(failed).get()
            assertEquals(1, towns.boughtSince(today), "While someone buys one, its place is taken")
            towns.change(failed.id) { it.copy(state = Town.State.GONE) }.get()
            assertEquals(0, towns.boughtSince(today))

            towns.buy(1)
            val second = towns.buy(2, robin, "Oak")
            towns.change(second.id) { it.copy(state = Town.State.GONE) }.get()
            assertEquals(TownRegistry.Refused.TODAY, towns.ask(3, UUID(0, 3), "Fir", newPerDay = 2, today = today).second)
        }
        open { towns ->
            assertEquals(2, towns.boughtSince(today))
            assertEquals(TownRegistry.Refused.TODAY, towns.ask(3, UUID(0, 3), "Fir", newPerDay = 2, today = today).second)
            assertEquals(0, towns.boughtSince(System.currentTimeMillis() + 1000), "Tomorrow it starts again")
            assertNotNull(towns.ask(3, UUID(0, 3), "Fir", newPerDay = 2, today = System.currentTimeMillis() + 1000).first)
            assertNotNull(towns.ask(4, UUID(0, 4), "Yew", newPerDay = 0, today = today).first, "0 is no limit")
        }
    }

    @Test
    fun `many at once, and not one more than a day allows`() = open { towns ->
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        val answers = (1..40).map { n -> pool.submit<Town?> { start.await(); towns.ask(n, UUID(0, n.toLong()), "Town $n", newPerDay = 3).first } }
        start.countDown()
        assertEquals(3, answers.count { it.get() != null })
        pool.shutdown()
        Unit
    }

    @Test
    fun `many at once for one camp, and only one gets it`() = open { towns ->
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        val answers = (1..40).map { n -> pool.submit<Town?> { start.await(); towns.ask(1, UUID(0, n.toLong()), "Town $n").first } }
        start.countDown()
        assertEquals(1, answers.mapNotNull { it.get(10, TimeUnit.SECONDS) }.size)
        pool.shutdown()
        Unit
    }

    @Test
    fun `changes at the same time don't undo each other`() = open { towns ->
        val id = towns.buy(1).id
        (1..50).map { n -> towns.change(id) { it.copy(helpers = it.helpers + Town.Helper(UUID(5, n.toLong()), "H$n")) } }.forEach { it.get() }
        assertEquals(50, towns.get(id)!!.helpers.size)
    }

    @Test
    fun `two towns never get the same name`() = open { towns ->
        val elm = towns.buy(1)
        towns.buy(2, robin, "Oak")
        assertNull(towns.rename(elm.id, "oak", 5).get())
        assertEquals("Elm", towns.get(elm.id)!!.name)
        assertEquals("ELM", towns.rename(elm.id, "ELM", 5).get()!!.name, "Its own name in capitals is fine")
        assertEquals(5, towns.get(elm.id)!!.renamedAt)
        assertEquals(5, towns.rename(elm.id, "Ash", null).get()!!.renamedAt, "Staff don't make the founder wait")
    }

    @Test
    fun `a change that can't be saved isn't used`() = open { towns ->
        val elm = towns.buy(1)
        assertTrue(runCatching { towns.change(elm.id) { it.copy(name = "x".repeat(65)) }.get() }.isFailure)
        assertEquals(elm, towns.get(elm.id))
    }

    @Test
    fun `towns of a world that's gone don't count, and come back with it`() {
        open { it.buy(1); Unit }
        open(worlds = emptySet()) { towns ->
            assertEquals(emptyList(), towns.all())
            assertEquals(emptyList(), towns.foundedBy(alex))
        }
        open { assertEquals(1, it.all().size) }
    }

    @Test
    fun `waiting and what staff allowed are kept`() {
        open { it.left(alex, 1234); it.allow(alex).get() }
        open { towns ->
            assertEquals(1234, towns.leftAt(alex))
            assertTrue(towns.isAllowed(alex))
            towns.usedAllowance(alex)
        }
        open { assertEquals(false, it.isAllowed(alex)) }
    }

    @Test
    fun `what people had when they bought and grew is saved, but not who they are`() = Database(folder).use { database ->
        val towns = TownRegistry(database) { true }
        towns.saveStats("claim", 6, 800, 500).get()
        towns.saveStats("stage-2", 20, 4000, 2500, days = 9).get()
        val rows = database.run { db -> db.createStatement().use { it.executeQuery("SELECT what, playtime_hours, balance, price, days FROM ft_stats ORDER BY id").use { rows ->
            generateSequence { if (rows.next()) (1..5).joinToString { column -> rows.getString(column) } else null }.toList()
        } } }.get()
        assertEquals(listOf("claim, 6, 800, 500, 0", "stage-2, 20, 4000, 2500, 9"), rows)
    }
}
