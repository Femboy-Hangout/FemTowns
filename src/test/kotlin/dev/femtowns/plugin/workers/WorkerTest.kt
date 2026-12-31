package dev.femtowns.plugin.workers

import dev.femtowns.plugin.buildings.Upkeep
import dev.femtowns.plugin.towns.Town
import dev.femtowns.plugin.workers.Worker.Kind
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkerTest {
    private val rules = WorkerRules()
    private val oak = "minecraft:oak_log"
    private val birch = "minecraft:birch_log"
    private val start = Instant.parse("2027-01-04T12:00:00Z")
    private fun hours(count: Long) = start.toEpochMilli() + Duration.ofHours(count).toMillis()
    private val worker = Worker(Kind.LUMBERJACK, oak, since = hours(0))

    @Test
    fun `a worker makes things one by one and stops after three days`() {
        assertEquals(0, worker.settled(hours(1), rules).total)
        assertEquals(1, worker.settled(hours(0) + 5_400_000, rules).total, "One in an hour and a half")
        assertEquals(16, worker.settled(hours(24), rules).total)
        assertEquals(47, worker.settled(hours(71), rules).total)
        for (day in 3L..400L) assertEquals(mapOf(oak to 48), worker.settled(hours(24 * day), rules).stored)
    }

    @Test
    fun `looking often never costs or gives anything`() {
        for (kind in Kind.entries) {
            var often = Worker(kind, kind.makes.first(), since = hours(0))
            for (minute in 1L..2 * 24 * 60) often = often.settled(hours(0) + minute * 60_000 + minute % 7, rules)
            assertEquals(2 * kind.perDay, often.total, "$kind")
        }
    }

    @Test
    fun `a full worker starts from now when something is taken out`() {
        val full = worker.settled(hours(24 * 30), rules)
        val taken = full.without(mapOf(oak to 48))
        assertEquals(0, taken.settled(hours(24 * 30), rules).total)
        assertEquals(16, taken.settled(hours(24 * 31), rules).total)
        assertEquals(8 + 16, full.without(mapOf(oak to 40)).settled(hours(24 * 31), rules).total)
    }

    @Test
    fun `what's done stays what it was when they make something else`() {
        val birchNow = worker.settled(hours(24), rules).copy(makes = birch)
        assertEquals(mapOf(oak to 16, birch to 16), birchNow.settled(hours(48), rules).stored)
        assertEquals(48, birchNow.settled(hours(24 * 9), rules).total, "Together they still fit in one storage")
    }

    @Test
    fun `a clock that goes back is harmless`() {
        val later = worker.copy(since = hours(500)).settled(hours(0), rules)
        assertEquals(0, later.total)
        assertEquals(16, later.settled(hours(24), rules).total)
    }

    @Test
    fun `nothing is made while the town is paused`() {
        val town = Town(1, 1, UUID(0, 1), 0, 0, UUID(0, 2), "Alex", "Elm", "Elm", stage = 2, upkeep = Upkeep(due = start), workers = mapOf(1 to worker.copy(since = hours(-24))))
        fun total(town: Town, hour: Long) = town.workers.getValue(1).settled(town.workingUntil(Instant.ofEpochMilli(hours(hour))), rules).total
        val paused = town.with(town.upkeep!!.check(start, 150), start)
        assertTrue(paused.isPaused)
        assertEquals(16, total(paused, 0))
        assertEquals(16, total(paused, 40))
        val back = start + Duration.ofHours(40)
        val going = paused.with(paused.upkeep!!.fill(150, 150).check(back, 150), back)
        assertTrue(!going.isPaused)
        assertEquals(16, total(going, 40), "Not for the time it was paused")
        assertEquals(32, total(going, 64))
        assertEquals(going, going.with(going.upkeep!!.check(back, 150), back), "Every minute this is asked again")
    }

    @Test
    fun `nobody gets more than they can carry`() {
        val stored = mapOf(oak to 40, birch to 8)
        fun fit(empty: Int, beside: Map<String, Int> = emptyMap()) = Worker.fitting(stored, empty, beside) { 64 }
        assertEquals(stored, fit(2))
        assertEquals(mapOf(oak to 40), fit(1))
        assertEquals(emptyMap(), fit(0))
        assertEquals(mapOf(oak to 4, birch to 8), fit(0, mapOf(oak to 4, birch to 60)))
        assertEquals(stored, fit(1, mapOf(oak to 40)))
        assertEquals(mapOf(oak to 100), Worker.fitting(mapOf(oak to 200), 1, mapOf(oak to 36)) { 64 })
        assertEquals(mapOf("minecraft:gone" to 5), Worker.fitting(mapOf("minecraft:gone" to 5), 0, emptyMap()) { 0 })
    }

    @Test
    fun `more workers with every stage`() = assertEquals(listOf(0, 1, 2, 5), (1..4).map(Worker::slots))

    private fun read(text: String, warnings: MutableList<String> = ArrayList()) = WorkerRules.read(YamlConfiguration().apply { loadFromString(text) }, { true }, warnings::add) to warnings

    @Test
    fun `the bundled file has the same defaults as the code`() {
        val (bundled, warnings) = read(File("src/main/resources/workers.yml").readText())
        assertEquals(WorkerRules(), bundled)
        assertEquals(emptyList(), warnings)
        assertEquals(WorkerRules(), read("").first)
        assertEquals(emptyList(), Kind.entries.flatMap { it.makes }.filter { Material.matchMaterial(it) == null })
    }

    @Test
    fun `nonsense uses the default and is reported`() {
        val (rules, warnings) = read("storage-days: 0\nworkers:\n  mason: { makes: [stoone], a-day: many }\n  fisher: { makes: [cod, nothing_at_all], a-day: 4 }")
        assertEquals(3, rules.days)
        assertEquals(WorkerRules().of(Kind.MASON), rules.of(Kind.MASON))
        assertEquals(WorkerRules.Work(listOf("minecraft:cod"), 4), rules.of(Kind.FISHER))
        assertEquals(5, warnings.size, "$warnings")
    }

    @Test
    fun `something that's not in the file anymore isn't made anymore`() {
        val changed = rules.copy(kinds = rules.kinds + (Kind.LUMBERJACK to WorkerRules.Work(listOf(birch), 16)))
        assertEquals(mapOf(birch to 16), worker.settled(hours(24), changed).stored)
    }
}
