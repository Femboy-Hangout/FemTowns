package dev.femtowns.plugin.workers

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Villager
import java.util.concurrent.TimeUnit

/**
 * Someone who makes things for a town. Nothing runs in the background: what they made is worked out from the time that went by
 * since [since]. Never changes, like the town it's saved with. Items have their full name, `minecraft:oak_log`.
 */
data class Worker(
    val kind: Kind,
    /** What they're working on now. */
    val makes: String,
    /** What was in storage at [since]. There can be more kinds, from before they were told to make something else. */
    val stored: Map<String, Int> = emptyMap(),
    val since: Long,
    /** When another worker came for the last time. Null for the first one, so a mistake can be fixed right away. */
    val changedAt: Long? = null,
) {
    /** The looks are fixed. What they make is only the default, workers.yml can change that. */
    enum class Kind(val tool: Material, val makes: List<String>, val perDay: Int) {
        LUMBERJACK(Material.IRON_AXE, listOf("minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log"), 16),
        FARMER(Material.IRON_HOE, listOf("minecraft:wheat", "minecraft:carrot", "minecraft:potato"), 32),
        FISHER(Material.FISHING_ROD, listOf("minecraft:cod", "minecraft:salmon"), 8),
        MASON(Material.IRON_PICKAXE, listOf("minecraft:cobblestone"), 64),
        SHEPHERD(Material.SHEARS, listOf("minecraft:white_wool"), 16);

        val id = name.lowercase()
        val label = "workers.$id"

        /** Not a value of the enum: villager jobs only exist on a running server. */
        fun job(): Villager.Profession = when (this) {
            LUMBERJACK -> Villager.Profession.FLETCHER
            FARMER -> Villager.Profession.FARMER
            FISHER -> Villager.Profession.FISHERMAN
            MASON -> Villager.Profession.MASON
            SHEPHERD -> Villager.Profession.SHEPHERD
        }
    }

    val total get() = stored.values.sum()

    /** The same worker with everything that's done by [now] in storage. The time for what's only half done isn't lost. */
    fun settled(now: Long, rules: WorkerRules): Worker {
        val room = (rules.most(kind) - total).coerceAtLeast(0)
        val perDay = rules.of(kind).perDay.toLong()
        val made = (now - since).coerceAtLeast(0) * perDay / DAY
        // Full: they stop, and start again when something is taken out.
        if (made >= room) return put(room, rules).copy(since = now)
        return put(made.toInt(), rules).copy(since = minOf(since, now) + made * DAY / perDay)
    }

    /** What they work on. It can be gone from workers.yml since they were told. */
    fun making(rules: WorkerRules): String = rules.of(kind).makes.let { all -> makes.takeIf { it in all } ?: all.first() }

    private fun put(count: Int, rules: WorkerRules): Worker {
        val item = making(rules)
        return if (count == 0) this else copy(stored = stored + (item to (stored[item] ?: 0) + count))
    }

    fun without(items: Map<String, Int>) = copy(stored = stored.mapValues { (item, count) -> count - (items[item] ?: 0) }.filterValues { it > 0 })

    /** Milliseconds until the storage is full, for a worker that's [settled]. */
    fun untilFull(rules: WorkerRules): Long = (rules.most(kind) - total).coerceAtLeast(0) * DAY / rules.of(kind).perDay

    companion object {
        private val DAY = TimeUnit.DAYS.toMillis(1)

        /** How many workers a town of this stage has. A Market Town has all of them. */
        fun slots(stage: Int): Int = when {
            stage < 2 -> 0
            stage == 2 -> 1
            stage == 3 -> 2
            else -> Kind.entries.size
        }

        /**
         * How much of [stored] someone can carry who has [empty] free slots, and room for [beside] on stacks they have already.
         * An item that doesn't exist anymore has a [stack] of 0. It takes no room, so it can't fill a storage forever.
         */
        fun fitting(stored: Map<String, Int>, empty: Int, beside: Map<String, Int>, stack: (String) -> Int): Map<String, Int> {
            var free = empty
            return stored.mapValues { (item, count) ->
                val size = stack(item)
                if (size == 0) return@mapValues count
                val onStacks = minOf(count, beside[item] ?: 0)
                val slots = minOf(free, (count - onStacks + size - 1) / size)
                free -= slots
                onStacks + minOf(count - onStacks, slots * size)
            }.filterValues { it > 0 }
        }
    }
}

/** Everything in workers.yml. */
data class WorkerRules(
    /** Storage holds what they make in this many days. */
    val days: Int = 3,
    val daysBetweenChanges: Int = 7,
    val kinds: Map<Worker.Kind, Work> = Worker.Kind.entries.associateWith { Work(it.makes, it.perDay) },
) {
    data class Work(val makes: List<String>, val perDay: Int)

    fun of(kind: Worker.Kind): Work = kinds.getValue(kind)
    fun most(kind: Worker.Kind): Int = of(kind).perDay * days

    companion object {
        const val FILE = "workers.yml"
        /** So they fit in the menu next to each other. */
        private const val MOST_ITEMS = 7

        /** Uses the default for what's wrong, and tells [warn]. */
        fun read(yaml: ConfigurationSection, isItem: (Material) -> Boolean = { it.isItem && !it.isAir }, warn: (String) -> Unit): WorkerRules {
            fun number(key: String, default: Int, range: IntRange): Int {
                if (!yaml.contains(key, true)) return default
                return (yaml.get(key) as? Int)?.takeIf { it in range } ?: default.also { warn("[$FILE] '$key' has to be a whole number from ${range.first} to ${range.last} - using $default.") }
            }
            val normal = WorkerRules()
            return WorkerRules(
                days = number("storage-days", normal.days, 1..30),
                daysBetweenChanges = number("days-between-changes", normal.daysBetweenChanges, 0..365),
                kinds = Worker.Kind.entries.associateWith { kind ->
                    val key = "workers.${kind.id}"
                    val items = yaml.getStringList("$key.makes").mapNotNull { name ->
                        Material.matchMaterial(name)?.takeIf(isItem)?.key?.toString().also { if (it == null) warn("[$FILE] '$key.makes' is wrong: there's no item called $name.") }
                    }.distinct()
                    if (items.size > MOST_ITEMS) warn("[$FILE] '$key.makes' can have $MOST_ITEMS items, so the rest is left out.")
                    if (items.isEmpty() && yaml.contains("$key.makes", true)) warn("[$FILE] '$key.makes' has nothing that works - using the default.")
                    Work(items.take(MOST_ITEMS).ifEmpty { kind.makes }, number("$key.a-day", kind.perDay, 1..1000))
                },
            )
        }
    }
}
