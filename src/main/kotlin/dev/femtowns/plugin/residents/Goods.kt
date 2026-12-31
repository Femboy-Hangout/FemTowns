package dev.femtowns.plugin.residents

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.Random

/** Something the trader can have, from trades.yml. With more than one of [items] he has one of them each week. */
data class Good(val id: String, val items: List<Material>, val amount: Int, val price: Int, val rare: Boolean)

/** What a trader has this week. */
data class Offer(val good: Good, val item: Material)

/** Everything in trades.yml, and who gets what. It's worked out from the town and the week, so nothing has to be saved for it. */
data class Goods(val inCamp: Int = 3, val stock: Int = 5, val perPlayer: Int = 2, val all: List<Good> = emptyList()) {
    fun stockOf(good: Good) = if (good.rare) 1 else stock
    fun mostFor(good: Good) = if (good.rare) 1 else perPlayer

    /** The same town always has the same in the same week. A stage more adds something and changes nothing else. */
    fun offers(town: Int, monday: LocalDate, stage: Int): List<Offer> {
        val chance = random(town * 1_000_003L xor monday.toEpochDay() * 0x9E3779B97F4A7C15uL.toLong())
        val (rare, normal) = all.sortedBy { it.id }.partition { it.rare }
        fun Good.offer() = Offer(this, items[random(id.hashCode() * 31L + town * 1_000_003L + monday.toEpochDay()).nextInt(items.size)])
        val picks = normal.shuffled(chance).take(inCamp + stage - 1).map { it.offer() }
        return if (stage >= MARKET_TOWN && rare.isNotEmpty()) picks + rare[chance.nextInt(rare.size)].offer() else picks
    }

    /** The first numbers of two seeds that are close look alike, so those are skipped. */
    private fun random(seed: Long) = Random(seed).also { chance -> repeat(8) { chance.nextLong() } }

    companion object {
        const val FILE = "trades.yml"
        private const val MARKET_TOWN = 4

        fun monday(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        /** Skips what's wrong, and tells [warn]. */
        fun read(yaml: ConfigurationSection, warn: (String) -> Unit): Goods {
            fun number(key: String, default: Int, range: IntRange): Int {
                if (!yaml.contains(key, true)) return default
                return (yaml.get(key) as? Int)?.takeIf { it in range } ?: default.also { warn("[$FILE] '$key' has to be a whole number from ${range.first} to ${range.last} - using $default.") }
            }

            fun list(name: String, rare: Boolean): List<Good> {
                val section = yaml.getConfigurationSection(name) ?: return emptyList()
                return section.getKeys(false).mapNotNull { id ->
                    val one = section.getConfigurationSection(id)
                    val names = one?.let { if (it.isList("item")) it.getStringList("item") else listOfNotNull(it.getString("item")) }.orEmpty()
                    val items = names.map { Material.matchMaterial(it.lowercase(Locale.ROOT)) }
                    val amount = one?.getInt("amount", 1) ?: 0
                    val price = one?.getInt("price", 0) ?: 0
                    val problem = when {
                        id.startsWith(Sales.HORSE) -> "the name can't start with ${Sales.HORSE}"
                        id.length > LONGEST_ID -> "the name can have $LONGEST_ID characters"
                        items.isEmpty() -> "there's no item"
                        items.any { it == null || !it.isItem || it.isAir } -> "there's no item called ${names[items.indexOfFirst { it == null || !it.isItem || it.isAir }]}"
                        items.any { amount !in 1..it!!.maxStackSize.coerceAtLeast(9) } -> "the amount has to be from 1 to a full stack"
                        price !in 1..1_000_000 -> "the price has to be from 1 to 1000000"
                        else -> null
                    }
                    if (problem != null) warn("[$FILE] '$name.$id' is left out: $problem.")
                    if (problem == null) Good(id, items.filterNotNull(), amount, price, rare) else null
                }
            }
            val normal = list("goods", rare = false)
            val rare = list("rare", rare = true).filter { one ->
                (normal.none { it.id == one.id }).also { if (!it) warn("[$FILE] '${one.id}' is in both lists, so the rare one is left out.") }
            }
            // A menu row fits seven.
            return Goods(number("goods-in-a-camp", 3, 1..20), number("stock", 5, 1..1000), number("per-player", 2, 1..1000), normal + rare)
        }

        private const val LONGEST_ID = 40
    }
}
