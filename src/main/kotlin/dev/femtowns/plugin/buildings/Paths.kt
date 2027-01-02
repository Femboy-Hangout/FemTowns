package dev.femtowns.plugin.buildings

import org.bukkit.block.BlockFace
import kotlin.math.abs
import kotlin.math.sign

/**
 * The paths of a town: from the campfire straight out to every side that has buildings, then along their fronts to the
 * doors. In a Market Town two of them go on to the corners, and one goes straight on to the gate. Where a building stands higher or lower than the camp, the steps are in that last part.
 */
object Paths {
    /**
     * One block of path, counted from the campfire. Without a [y] it just follows the ground. [stairs] is the way up when
     * it's a step.
     */
    data class Cell(val x: Int, val z: Int, val y: Int? = null, val stairs: BlockFace? = null)

    /** Outside the fire and its seats. */
    const val START = 5
    /** The strip between the camp and the buildings. */
    private val STRIP = 14..15

    /** [level] is how high a building stands: as high as the camp, unless it is from before 0.13.0. [camp] the ground the campfire stands on. */
    fun cells(stage: Int, camp: Int, level: (Plot) -> Int): List<Cell> {
        val bySide = Plot.entries.filter { it.isNextToCamp && it.stage <= stage }.groupBy { Turn.of(it.area) }
        val more = if (Plot.GATE.stage > stage) emptyList() else toGate(camp, level(Plot.GATE)) + listOf(Plot.TOWN_HALL, Plot.GUARD_HOUSE).flatMap { toCorner(it, level) }
        return more + bySide.flatMap { (side, plots) ->
            val out = (START..<STRIP.first).flatMap { far -> (-1..1).map { along -> at(side, far, along) } }
            val middle = STRIP.flatMap { far -> (-1..1).map { along -> at(side, far, along).copy(y = camp) } }
            out + middle + plots.flatMap { toDoor(it, side, camp, level(it)) }
        }
    }

    /** One row of a path through the camp: how high, and whether it's a step up or down when you walk away from the fire. */
    data class Row(val y: Int, val step: Int)

    /**
     * The path from the fire to the strip at [camp] height, over ground that isn't flat. [ground] is the height of every row, or null
     * where something stands. It follows the ground as far as it can with one step per row, and ends level with the strip.
     */
    fun overHills(ground: List<Int?>, camp: Int): List<Row> {
        val heights = IntArray(ground.size)
        var last = camp
        for (i in ground.indices) { last = (ground[i] ?: last).coerceIn(last - 1, last + 1); heights[i] = last }
        // The strip has no steps of its own here, so the last row has to be level with it.
        heights[heights.lastIndex] = camp
        for (i in ground.indices.reversed().drop(1)) heights[i] = heights[i].coerceIn(heights[i + 1] - 1, heights[i + 1] + 1)
        return heights.indices.map { i ->
            val before = if (i == 0) camp else heights[i - 1]
            Row(maxOf(heights[i], before), (heights[i] - before).sign)
        }
    }

    /** How far the door of a building is from the middle of its side. */
    fun door(plot: Plot): Int {
        val (dx, dz) = if (plot.isNextToCamp) Turn.of(plot.area).place(DOOR, 0, SIDE_WIDTH, SIDE_DEPTH) else Turn.of(plot.area).place(CORNER_DOOR, 0, plot.area.width, plot.area.depth)
        return if (isEastOrWest(Turn.of(plot.area))) plot.area.z.first + dz else plot.area.x.first + dx
    }

    private fun toDoor(plot: Plot, side: Turn, camp: Int, level: Int): List<Cell> {
        val door = door(plot)
        return climb(2..abs(door) + 1, camp, level, facing(side, door.sign), before = abs(door)) { along -> STRIP.map { far -> at(side, far, along * door.sign) } }
    }

    /** From the door of the building before it, which can be higher or lower than the camp, and then one more row to the front. */
    private fun toCorner(plot: Plot, level: (Plot) -> Int): List<Cell> {
        val side = Turn.of(plot.area)
        val door = door(plot)
        val near = Plot.entries.first { it.isNextToCamp && Turn.of(it.area) == side && door(it).sign == door.sign }
        val road = climb(abs(door(near)) + 2..abs(door) + 1, level(near), level(plot), facing(side, door.sign), before = abs(door) - 1) { along -> STRIP.map { far -> at(side, far, along * door.sign) } }
        return road + (-1..1).map { at(side, STRIP.last + 1, door + it).copy(y = level(plot)) }
    }

    private fun toGate(camp: Int, level: Int): List<Cell> =
        climb(STRIP.last + 1..<Plot.GATE.area.z.first, camp, level, BlockFace.SOUTH, before = Plot.GATE.area.z.first) { far -> (-1..1).map { at(Turn.of(Plot.GATE.area), far, it) } }

    /** One step per block, starting right away, so it's level again [before] the end. [row] is one row of the path, and [outward] is where it goes. */
    private fun climb(rows: IntRange, from: Int, to: Int, outward: BlockFace, before: Int, row: (Int) -> List<Cell>): List<Cell> {
        fun height(at: Int) = from + (to - from).sign * minOf(abs(to - from), at - rows.first + 1)
        check(height(before - 1) == to) { "It's too high or too low for a path of ${rows.count()}" }
        return rows.flatMap { number ->
            val here = height(number)
            val last = height(number - 1)
            row(number).map { cell ->
                when {
                    here > last -> cell.copy(y = here, stairs = outward)
                    here < last -> cell.copy(y = last, stairs = outward.oppositeFace)
                    else -> cell.copy(y = here)
                }
            }
        }
    }

    private fun isEastOrWest(side: Turn) = side == Turn.CLOCKWISE || side == Turn.COUNTERCLOCKWISE

    private fun at(side: Turn, far: Int, along: Int) = when (side) {
        Turn.NONE -> Cell(along, far)
        Turn.HALF -> Cell(along, -far)
        Turn.COUNTERCLOCKWISE -> Cell(far, along)
        Turn.CLOCKWISE -> Cell(-far, along)
    }

    private fun facing(side: Turn, away: Int) =
        if (isEastOrWest(side)) (if (away > 0) BlockFace.SOUTH else BlockFace.NORTH) else (if (away > 0) BlockFace.EAST else BlockFace.WEST)

    /** Every building next to the camp is this big in its file, with its door in this column. */
    private const val SIDE_WIDTH = 12
    private const val SIDE_DEPTH = 15
    private const val DOOR = 6
    /** In the corners they're 16 wide, with the door here. */
    private const val CORNER_DOOR = 7
}
