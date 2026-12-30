package dev.femtowns.plugin.economy

import java.util.UUID

/** The players' money. Only whole amounts. Every call asks the economy again, so nothing goes stale. */
interface Money {
    enum class Paid { YES, TOO_LITTLE, NOT_WORKING }

    /** The name of the economy, or null when there isn't one. */
    val name: String?

    /** Null when the economy doesn't answer. */
    fun balance(player: UUID): Long?

    fun take(player: UUID, amount: Int): Paid

    /** False when it didn't arrive. */
    fun give(player: UUID, amount: Int): Boolean

    /** The amount the way the economy writes it, like "ƒ25". */
    fun format(amount: Int): String
}

enum class Purchase { DONE, TOO_LITTLE, NOT_WORKING, FAILED, FAILED_AND_NOT_REFUNDED }

/**
 * Takes [amount], then does [work]. When that goes wrong the player gets the money back.
 *
 * Only for small things that are over in a moment. It remembers nothing, so a server that crashes right in the middle
 * can't finish or refund it. Buying a camp needs more than this.
 */
fun Money.buy(player: UUID, amount: Int, onError: (Exception) -> Unit, work: () -> Unit): Purchase {
    when (take(player, amount)) {
        Money.Paid.TOO_LITTLE -> return Purchase.TOO_LITTLE
        Money.Paid.NOT_WORKING -> return Purchase.NOT_WORKING
        Money.Paid.YES -> Unit
    }
    return try {
        work()
        Purchase.DONE
    } catch (e: Exception) {
        onError(e)
        if (give(player, amount)) Purchase.FAILED else Purchase.FAILED_AND_NOT_REFUNDED
    }
}
