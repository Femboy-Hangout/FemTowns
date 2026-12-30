package dev.femtowns.plugin.towns

import dev.femtowns.plugin.storage.Database
import org.junit.jupiter.api.io.TempDir
import java.io.File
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

    private fun TownRegistry.ask(camp: Int, player: UUID = alex, name: String = "Elm", most: Int = 40, perPlayer: Int = 1) =
        reserve(most, perPlayer, camp, world, 100, 200, player, "Alex", name, "Alex_Town")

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
}
