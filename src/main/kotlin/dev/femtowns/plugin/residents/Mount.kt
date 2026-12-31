package dev.femtowns.plugin.residents

import org.bukkit.entity.Horse
import java.time.LocalDate
import java.util.Locale
import java.util.Random
import kotlin.math.roundToInt

/** A horse from the stable: what it looks like and what it can do. [health], [speed] and [jump] are what the game calls them. */
data class Mount(val colour: Horse.Color, val style: Horse.Style, val health: Int, val speed: Double, val jump: Double) {
    /** For people: half hearts count as half. */
    val hearts get() = one(health / 2.0)
    val blocksPerSecond get() = one(speed * 42.16)
    /** How high a fence it takes, from the game's own way of jumping. */
    val height get() = one(-0.1817584952 * jump * jump * jump + 3.689713992 * jump * jump + 2.128599134 * jump - 0.343930367)

    private fun one(number: Double) = "%.1f".format(Locale.ENGLISH, number)

    fun write() = listOf(colour.name, style.name, health, speed, jump).joinToString(";")

    companion object {
        /** The founder's free one. */
        const val GIFT = 0
        /** The stalls, from the cheapest to the best. */
        val STALLS = 1..3

        private class Kind(val health: IntRange, val speed: ClosedFloatingPointRange<Double>, val jump: ClosedFloatingPointRange<Double>)

        /** The game's horses have 15 to 30 health, 0.1125 to 0.3375 speed and 0.4 to 1.0 jump. */
        private val KINDS = listOf(Kind(18..22, 0.17..0.21, 0.50..0.65), Kind(22..26, 0.22..0.27, 0.65..0.80), Kind(27..30, 0.28..0.3375, 0.85..1.0))

        /** The same town always has the same horses in the same week, so they don't have to be saved. */
        fun of(town: Int, week: LocalDate, stall: Int): Mount {
            val kind = KINDS[if (stall == GIFT) 1 else stall - 1]
            val chance = Random((town * 1_000_003L + stall) xor week.toEpochDay() * 0x9E3779B97F4A7C15uL.toLong())
            // The first numbers of two seeds that are close look alike.
            repeat(8) { chance.nextLong() }
            fun within(range: ClosedFloatingPointRange<Double>) = ((range.start + chance.nextDouble() * (range.endInclusive - range.start)) * 10_000).roundToInt() / 10_000.0
            return Mount(
                Horse.Color.entries[chance.nextInt(Horse.Color.entries.size)], Horse.Style.entries[chance.nextInt(Horse.Style.entries.size)],
                kind.health.first + chance.nextInt(kind.health.last - kind.health.first + 1), within(kind.speed), within(kind.jump),
            )
        }

        /** Null when it isn't one of ours. */
        fun read(text: String): Mount? = runCatching {
            val (colour, style, health, speed, jump) = text.split(';')
            Mount(Horse.Color.valueOf(colour), Horse.Style.valueOf(style), health.toInt(), speed.toDouble(), jump.toDouble())
        }.getOrNull()
    }
}
