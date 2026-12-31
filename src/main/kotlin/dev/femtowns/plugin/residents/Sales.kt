package dev.femtowns.plugin.residents

import dev.femtowns.plugin.storage.Database
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * What traders sold. A sale is saved before it's paid, so the stock can never be sold twice, and what someone may have
 * paid for when the server crashed is [owed] to them. Safe from any thread.
 */
class Sales(private val database: Database) {
    data class Sale(val id: Long, val town: Int, val week: LocalDate, val good: String, val player: UUID, val item: String, val amount: Int, val done: Boolean)

    private val all = ConcurrentHashMap<Long, Sale>()
    private val lastId = AtomicLong()
    private val owed = ConcurrentHashMap.newKeySet<Long>()

    init {
        database.run { db ->
            db.createStatement().use { statement ->
                // Two weeks back is more than enough. What's owed always stays, and who had their free horse too.
                statement.executeUpdate("DELETE FROM ft_sales WHERE done AND good <> '$GIFT' AND week < ${LocalDate.now().toEpochDay() - 14}")
                statement.executeQuery("SELECT id, town, week, good, player, item, amount, done FROM ft_sales").use { rows ->
                    while (rows.next()) {
                        val sale = Sale(rows.getLong(1), rows.getInt(2), LocalDate.ofEpochDay(rows.getLong(3)), rows.getString(4), rows.getObject(5, UUID::class.java), rows.getString(6), rows.getInt(7), rows.getBoolean(8))
                        all[sale.id] = sale
                        lastId.accumulateAndGet(sale.id, ::maxOf)
                        if (!sale.done) owed += sale.id
                    }
                }
            }
        }.join()
    }

    private fun of(town: Int, week: LocalDate, good: Good) = all.values.filter { it.town == town && it.week == week && it.good == good.id }

    fun left(town: Int, week: LocalDate, good: Good, stock: Int): Int = (stock - of(town, week, good).size).coerceAtLeast(0)
    fun bought(town: Int, week: LocalDate, good: Good, player: UUID): Int = of(town, week, good).count { it.player == player }

    fun begin(town: Int, week: LocalDate, offer: Offer, player: UUID, stock: Int, most: Int) = begin(town, week, offer.good.id, player, offer.item.key.toString(), offer.good.amount) { when {
        left(town, week, offer.good, stock) == 0 -> "trader.sold-out-now"
        bought(town, week, offer.good, player) >= most -> "trader.had-enough-now"
        else -> null
    } }

    // Horses. A good in trades.yml can't have a name that starts like theirs.

    fun isHorseSold(town: Int, week: LocalDate, stall: Int) = all.values.any { it.town == town && it.week == week && it.good == "$HORSE$stall" }

    /** In any town. The free one doesn't count. */
    fun horsesOf(player: UUID, week: LocalDate) = all.values.count { it.player == player && it.week == week && it.good != GIFT && it.good.startsWith(HORSE) }

    /** Once ever, also in another town. */
    fun hadGift(player: UUID) = all.values.any { it.player == player && it.good == GIFT }

    fun beginHorse(town: Int, week: LocalDate, stall: Int, player: UUID) = begin(town, week, "$HORSE$stall", player, "horse", 1) { when {
        stall == Mount.GIFT -> if (hadGift(player)) "stable.had-free" else null
        isHorseSold(town, week, stall) -> "stable.gone"
        horsesOf(player, week) > 0 -> "stable.had-one-now"
        else -> null
    } }

    /** The sale, or the text that says why not. [refusal] is asked when nothing else can be sold in between. */
    private fun begin(town: Int, week: LocalDate, good: String, player: UUID, item: String, amount: Int, refusal: () -> String?): CompletableFuture<Pair<Sale?, String?>> {
        var made: Sale? = null
        return database.run { db ->
            refusal()?.let { return@run null to it }
            val sale = Sale(lastId.incrementAndGet(), town, week, good, player, item, amount, done = false)
            db.prepareStatement("INSERT INTO ft_sales (id, town, week, good, player, item, amount, done) VALUES (?, ?, ?, ?, ?, ?, ?, FALSE)").use {
                it.setLong(1, sale.id); it.setInt(2, town); it.setLong(3, week.toEpochDay()); it.setString(4, sale.good); it.setObject(5, player); it.setString(6, sale.item); it.setInt(7, sale.amount)
                it.executeUpdate()
            }
            // Before the next job on this thread, or that one would sell the same.
            all[sale.id] = sale
            made = sale
            sale to null
        }.whenComplete { _, error -> if (error != null) made?.let { all.remove(it.id) } }
    }

    /** They have it. */
    fun finish(id: Long): CompletableFuture<Void> {
        owed -= id
        return database.run { db -> db.prepareStatement("UPDATE ft_sales SET done = TRUE WHERE id = ?").use { it.setLong(1, id); it.executeUpdate() } }
            .thenAccept { all.computeIfPresent(id) { _, sale -> sale.copy(done = true) } }
    }

    /** Nothing was paid, or it was given back. */
    fun cancel(id: Long): CompletableFuture<Void> =
        database.run { db -> db.prepareStatement("DELETE FROM ft_sales WHERE id = ?").use { it.setLong(1, id); it.executeUpdate() } }.thenAccept { all.remove(id) }

    /** From before the last start: it may be paid, and they may not have it. Each is only given out once. */
    fun takeOwed(player: UUID, horses: Boolean): List<Sale> = owed.mapNotNull(all::get).filter { it.player == player && it.good.startsWith(HORSE) == horses && owed.remove(it.id) }

    /** They were gone before they could get it. */
    fun keepOwed(sale: Sale) { owed += sale.id }

    companion object {
        const val HORSE = "horse:"
        private const val GIFT = HORSE + Mount.GIFT

        /** Which stall a horse came from, or null for anything else. */
        fun stall(good: String): Int? = if (good.startsWith(HORSE)) good.removePrefix(HORSE).toIntOrNull() else null
    }
}
