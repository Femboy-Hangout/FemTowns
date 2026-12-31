package dev.femtowns.plugin.residents

import dev.femtowns.plugin.storage.Database
import org.bukkit.Material
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class SalesTest {
    @TempDir
    lateinit var folder: File
    private val offer = Offer(Good("ice", listOf(Material.PACKED_ICE), 16, 60, rare = false), Material.PACKED_ICE)
    private val week = Goods.monday(LocalDate.now())
    private val alex = UUID(0, 1)

    private fun <T> open(use: (Sales) -> T): T = Database(folder).use { use(Sales(it)) }

    @Test
    fun `nothing is sold twice, however many ask at once`() = open { sales ->
        val answers = (1..60).map { sales.begin(1, week, offer, UUID(0, it % 10L), 5, 2) }.map { it.get() }
        assertEquals(5, answers.count { it.first != null })
        assertEquals(0, sales.left(1, week, offer.good, 5))
        for (player in 0..9L) assert(sales.bought(1, week, offer.good, UUID(0, player)) <= 2)
        assertEquals(5, sales.left(2, week, offer.good, 5), "Another town has its own")
        assertEquals(5, sales.left(1, week.plusWeeks(1), offer.good, 5), "Next week there's more")
    }

    @Test
    fun `one player can't take everything`() = open { sales ->
        repeat(2) { assertEquals(null, sales.begin(1, week, offer, alex, 5, 2).get().second) }
        assertEquals("trader.had-enough-now", sales.begin(1, week, offer, alex, 5, 2).get().second)
        val other = sales.begin(1, week, offer, UUID(0, 2), 5, 2).get().first!!
        sales.cancel(other.id).get()
        assertEquals(3, sales.left(1, week, offer.good, 5), "It wasn't put back")
    }

    @Test
    fun `one horse a week for everyone, and a free one once ever`() {
        val robin = UUID(0, 2)
        open { sales ->
            assertEquals(null, sales.beginHorse(1, week, 2, alex).get().second)
            assertEquals("stable.gone", sales.beginHorse(1, week, 2, robin).get().second)
            assertEquals("stable.had-one-now", sales.beginHorse(2, week, 1, alex).get().second, "Not in another town either")
            assertEquals(null, sales.beginHorse(1, week.plusWeeks(1), 1, alex).get().second)
            // The free one is besides that.
            val gift = sales.beginHorse(1, week.minusWeeks(9), Mount.GIFT, alex).get().first!!
            sales.finish(gift.id).get()
            assertEquals("stable.had-free", sales.beginHorse(2, week, Mount.GIFT, alex).get().second)
            assertEquals(null, sales.beginHorse(1, week, Mount.GIFT, robin).get().second, "The next founder gets one too")
        }
        open { sales ->
            assertEquals(true, sales.hadGift(alex), "Old sales are forgotten, but not this")
            assertEquals(emptyList(), sales.takeOwed(robin, false), "The trader doesn't hand out horses")
            assertEquals(Mount.GIFT, Sales.stall(sales.takeOwed(robin, true).single().good))
        }
    }

    @Test
    fun `what was being bought during a crash is given once`() {
        open { sales ->
            sales.finish(sales.begin(1, week, offer, alex, 5, 2).get().first!!.id).get()
            sales.begin(1, week, offer, alex, 5, 2).get()
            assertEquals(emptyList(), sales.takeOwed(alex, false), "It's still going on")
        }
        open { sales ->
            assertEquals(emptyList(), sales.takeOwed(UUID(0, 2), false))
            val owed = sales.takeOwed(alex, false).single()
            assertEquals("minecraft:packed_ice" to 16, owed.item to owed.amount)
            assertEquals(emptyList(), sales.takeOwed(alex, false))
            sales.finish(owed.id).get()
            assertEquals(3, sales.left(1, week, offer.good, 5))
        }
        open { assertEquals(emptyList(), it.takeOwed(alex, false)) }
    }
}
