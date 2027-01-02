package dev.femtowns.plugin.buildings

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PathsTest {
    /** New towns are level. Houses from before 0.13.0 can be up to four higher or lower. */
    private val HEIGHTS = 66..74
    private val doors = Plot.entries.filter { it.isNextToCamp }

    @Test
    fun `you can walk to every door, however high or low the building is`() {
        for (level in HEIGHTS) for (plot in doors) {
            val cells = Paths.cells(4, 70) { if (it == plot) level else 70 }.filter { it.y != null }.associateBy { it.x to it.z }
            val side = Turn.of(plot.area)
            val door = Paths.door(plot)
            fun cell(along: Int) = cells.getValue(
                when (side) {
                    Turn.NONE -> along to 15
                    Turn.HALF -> along to -15
                    Turn.COUNTERCLOCKWISE -> 15 to along
                    Turn.CLOCKWISE -> -15 to along
                },
            )
            val walk = (0..abs(door)).map { cell(if (door > 0) it else -it) }
            assertEquals(70, walk.first().y)
            assertEquals(level to null, walk.last().y to walk.last().stairs, "$plot at $level")
            // Every change in height is a step you can walk up, one for every block of difference.
            assertEquals(abs(level - 70), walk.count { it.stairs != null }, "$plot at $level")
            // Where you stand on a step is half a block lower than its top.
            val feet = walk.map { it.y!! - if (it.stairs != null) 0.5 else 0.0 }
            for ((a, b) in feet.zipWithNext()) assertTrue(abs(a - b) <= 1.0, "$plot at $level: $feet")
            for ((a, b) in walk.zipWithNext()) if (a.stairs == null && b.stairs == null) assertEquals(a.y, b.y, "$plot at $level")
        }
    }

    /** Every height a corner and the building before it can have together. */
    @Test
    fun `you can walk to the corners and the gate too`() {
        val heights = HEIGHTS
        fun check(walk: List<Paths.Cell>, end: Int, what: String) {
            assertEquals(end to null, walk.last().y to walk.last().stairs, what)
            val feet = walk.map { it.y!! - if (it.stairs != null) 0.5 else 0.0 }
            for ((a, b) in feet.zipWithNext()) assertTrue(abs(a - b) <= 1.0, "$what: $feet")
            for ((a, b) in walk.zipWithNext()) if (a.stairs == null && b.stairs == null) assertEquals(a.y, b.y, what)
        }
        for (near in heights) for (far in heights) {
            val cells = Paths.cells(4, 70) { if (it == Plot.STABLE || it == Plot.HOUSE) near else if (it == Plot.TOWN_HALL || it == Plot.GUARD_HOUSE) far else 70 }.filter { it.y != null }.associateBy { it.x to it.z }
            // North-east and south-west: along the front of the building before it, and then to the door.
            check((2..25).map { cells.getValue(it to -15) } + cells.getValue(25 to -16), far, "town hall $near $far")
            check((2..25).map { cells.getValue(-it to 15) } + cells.getValue(-25 to 16), far, "guard house $near $far")
        }
        for (level in heights) {
            val cells = Paths.cells(4, 70) { if (it == Plot.GATE) level else 70 }.associateBy { it.x to it.z }
            for (x in -1..1) check((14..30).map { cells.getValue(x to it) }, level, "gate $level")
        }
        assertEquals(listOf(25, -25), listOf(Plot.TOWN_HALL, Plot.GUARD_HOUSE).map(Paths::door))
    }

    /** Every kind of hill and hole there can be on the way out of the camp, up to three blocks from one row to the next. */
    @Test
    fun `you can walk out of the camp over a hill`() {
        val random = kotlin.random.Random(1)
        repeat(20_000) {
            var ground = 70
            val hills = List(9) { ground += random.nextInt(-3, 4); if (random.nextInt(8) == 0) null else ground }
            val walk = Paths.overHills(hills, 70)
            // How high you are before and after every row: a step takes you one up or down, and nothing else does.
            var height = 70
            for (row in walk) {
                assertEquals(maxOf(height, height + row.step), row.y, "$hills: $walk")
                height += row.step
            }
            assertEquals(70, height, "It doesn't end at the strip: $hills")
            // What it makes is ground too, so the next time it changes nothing.
            var at = 70
            assertEquals(walk, Paths.overHills(walk.map { at += it.step; at }, 70))
        }
        assertEquals(List(9) { Paths.Row(70, 0) }, Paths.overHills(List(9) { 70 }, 70))
        assertEquals(listOf(0, 0, 1, 1, 0, 0, 0, -1, -1), Paths.overHills(listOf(70, 70, 71, 73, 72, 72, 72, 73, 73), 70).map { it.step })
    }

    @Test
    fun `a new town has no steps at all`() = assertEquals(emptyList(), Paths.cells(4, 70) { 70 }.filter { it.stairs != null || it.y != null && it.y != 70 })

    @Test
    fun `steps go up towards the higher side`() {
        fun stairs(level: Int) = Paths.cells(2, 70) { if (it == Plot.SECOND_HOUSE) level else 70 }.mapNotNull { it.stairs }.toSet()
        assertEquals("EAST", stairs(72).single().name, "the house is east of the path and higher")
        assertEquals("WEST", stairs(68).single().name, "the house is lower, so up is back to the camp")
    }

    @Test
    fun `paths never touch a plot, the fire or each other's blocks`() {
        for (stage in 1..4) {
            val cells = Paths.cells(stage, 70) { 70 }
            assertEquals(cells.size, cells.map { it.x to it.z }.toSet().size)
            for (cell in cells) {
                assertEquals(null, Plot.at(cell.x, cell.z), "$cell")
                assertTrue(maxOf(abs(cell.x), abs(cell.z)) >= 5, "$cell is at the fire")
                assertTrue(cell.y == null || maxOf(abs(cell.x), abs(cell.z)) > 12, "$cell changes the camp's ground")
            }
        }
    }

    @Test
    fun `only sides with buildings get a path`() {
        assertTrue(Paths.cells(1, 70) { 70 }.isEmpty())
        assertTrue(Paths.cells(2, 70) { 70 }.none { it.z < -9 || it.x < -9 })
        assertTrue(Paths.cells(3, 70) { 70 }.any { it.z < -9 } && Paths.cells(3, 70) { 70 }.any { it.x < -9 })
    }
}
