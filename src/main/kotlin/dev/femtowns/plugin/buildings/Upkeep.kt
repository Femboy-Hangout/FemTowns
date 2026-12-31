package dev.femtowns.plugin.buildings

import java.time.Duration
import java.time.Instant

/**
 * A town's weekly upkeep. It's paid from the [purse], never from someone's own balance. When the purse can't pay, the town
 * is [paused] until it can. There's no debt: a paused town pays one week and goes on.
 */
data class Upkeep(val due: Instant, val purse: Long = 0, val paused: Boolean = false) {
    /** How much still fits in the purse. After an upgrade there can be room again. */
    fun room(price: Long): Long = (price * WEEKS_AHEAD - purse).coerceAtLeast(0)

    fun fill(amount: Long, price: Long): Upkeep {
        require(amount in 1..room(price)) { "$amount doesn't fit" }
        return copy(purse = purse + amount)
    }

    /** Call this now and then, and right after filling the purse. Takes at most one week each time. */
    fun check(now: Instant, price: Long): Upkeep {
        // Upkeep that's turned off in the settings can't keep a town paused, and isn't owed once it's turned on again.
        if (price == 0L) return if (paused || now >= due) Upkeep(due = now + WEEK, purse = purse) else this
        if (now < due) return this
        // From now, not from when it was due: with the server off for weeks nobody could have paid.
        if (purse < price) return if (paused) this else copy(due = now, paused = true)
        // Weeks the town didn't get anything for aren't charged, also when the server was off.
        val late = paused || Duration.between(due, now) >= WEEK
        return Upkeep(due = (if (late) now else due) + WEEK, purse = purse - price)
    }

    /** The founder says yes to a new stage: a week that's part of its price, whatever happened before. */
    fun startAgain(now: Instant) = start(now).copy(purse = purse)

    /** How long it goes on without putting anything in. */
    fun paidUntil(price: Long): Instant = if (price == 0L) due else due + WEEK.multipliedBy(purse / price)

    /** Whole weeks that weren't paid: 0 in the first week it's paused. */
    fun unpaidWeeks(now: Instant): Int = if (paused) (Duration.between(due, now).toDays() / 7).toInt().coerceAtLeast(0) else 0

    /** Time for staff to look at it. Nothing happens to the town by itself. */
    fun needsStaff(now: Instant): Boolean = unpaidWeeks(now) >= WEEKS_UNTIL_STAFF

    companion object {
        val WEEK: Duration = Duration.ofDays(7)
        const val WEEKS_AHEAD = 4
        const val WEEKS_UNTIL_STAFF = 4

        /** The first week after an upgrade is part of its price. */
        fun start(now: Instant) = Upkeep(due = now + WEEK)
    }
}
