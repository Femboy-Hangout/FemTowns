package dev.femtowns.plugin.towns

import dev.femtowns.plugin.storage.Database
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Someone paid, and then saving it goes wrong. */
class StepsTest {
    @TempDir
    lateinit var folder: File
    private val world = UUID(1, 1)
    private val broken = IllegalStateException("The disk is full")
    private var refunds = 0

    private fun <T> open(use: (TownRegistry) -> T): T = Database(folder).use { use(TownRegistry(it, setOf(world)::contains)) }

    private fun TownRegistry.paying(): Town {
        val town = assertNotNull(reserve(40, 0, 0, 1, 7, world, 100, 200, UUID(0, 1), "Alex", "Elm", "Alex_Town").first)
        begin(town).get()
        return assertNotNull(change(town.id) { it.copy(state = Town.State.PAYING) }.get())
    }

    private fun after(running: Boolean = true, callOff: () -> CompletableFuture<*>): Throwable =
        assertFailsWith<ExecutionException> { refundAfter<Unit>(broken, running, callOff) { refunds++ }.get() }

    @Test
    fun `the refund comes once it's saved that it's off`() {
        open { towns ->
            val town = towns.paying()
            val saved = CompletableFuture<Unit>()
            val answer = refundAfter<Unit>(broken, true, { saved.thenCompose { towns.change(town.id) { it.copy(state = Town.State.LEAVING) } } }) {
                assertEquals(Town.State.LEAVING, towns.atCamp(7)!!.state)
                refunds++
            }
            assertEquals(0, refunds)
            saved.complete(Unit)
            val error = assertFailsWith<ExecutionException> { answer.get() }
            assertEquals(broken, error.cause)
            assertFalse(error.isStillPaid)
        }
        assertEquals(1, refunds)
        open { assertEquals(Town.State.LEAVING, it.unfinished().single().state) }
    }

    @Test
    fun `no refund when the next start still finishes it`() {
        open { towns ->
            val town = towns.paying()
            assertTrue(after { towns.change(town.id) { throw broken } }.isStillPaid)
        }
        assertEquals(0, refunds)
        open { assertEquals(Town.State.PAYING, it.unfinished().single().state) }
    }

    @Test
    fun `a stopping server leaves it to the next start`() {
        var asked = false
        assertTrue(after(running = false) { asked = true; CompletableFuture.completedFuture(Unit) }.isStillPaid)
        assertFalse(asked)
        assertEquals(0, refunds)
    }
}
