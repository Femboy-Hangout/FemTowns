package dev.femtowns.plugin.economy

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyTest {
    private class Wallet(var balance: Int, val works: Boolean = true, val canRefund: Boolean = true) : Money {
        override val name = "Wallet"
        override fun balance(player: UUID) = balance.toLong()
        override fun take(player: UUID, amount: Int) = when {
            !works -> Money.Paid.NOT_WORKING
            balance < amount -> Money.Paid.TOO_LITTLE
            else -> Money.Paid.YES.also { balance -= amount }
        }
        override fun give(player: UUID, amount: Int) = canRefund.also { if (it) balance += amount }
        override fun format(amount: Int) = "$amount"
    }

    private var worked = 0
    private val errors = mutableListOf<Exception>()

    private fun Wallet.buy(fails: Boolean = false) = buy(UUID(0, 1), 100, errors::add) { worked++; if (fails) error("broke") }

    @Test
    fun `paying does the work once`() {
        val wallet = Wallet(100)
        assertEquals(Purchase.DONE, wallet.buy())
        assertEquals(0, wallet.balance)
        assertEquals(1, worked)
    }

    @Test
    fun `without the money nothing happens`() {
        val poor = Wallet(99)
        assertEquals(Purchase.TOO_LITTLE, poor.buy())
        assertEquals(99, poor.balance)
        assertEquals(Purchase.NOT_WORKING, Wallet(500, works = false).buy())
        assertEquals(0, worked)
    }

    @Test
    fun `when the work fails the money comes back`() {
        val wallet = Wallet(150)
        assertEquals(Purchase.FAILED, wallet.buy(fails = true))
        assertEquals(150, wallet.balance)
        assertEquals(1, errors.size)
        assertEquals(Purchase.FAILED_AND_NOT_REFUNDED, Wallet(150, canRefund = false).buy(fails = true))
    }
}
