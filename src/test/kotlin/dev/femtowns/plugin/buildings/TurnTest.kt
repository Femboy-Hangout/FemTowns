package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals

class TurnTest {
    @Test
    fun `every building looks at the camp`() {
        assertEquals(
            mapOf(
                Plot.HOUSE to Turn.NONE, Plot.SECOND_HOUSE to Turn.NONE, Plot.WELL to Turn.COUNTERCLOCKWISE, Plot.FARM to Turn.COUNTERCLOCKWISE,
                Plot.SMITHY to Turn.HALF, Plot.STABLE to Turn.HALF, Plot.MARKET to Turn.CLOCKWISE, Plot.THIRD_HOUSE to Turn.CLOCKWISE,
                Plot.TOWN_HALL to Turn.HALF, Plot.GUARD_HOUSE to Turn.NONE, Plot.GATE to Turn.NONE,
            ),
            Plot.entries.filterNot { it.isYard }.associateWith { Turn.of(it.area) },
        )
    }

    @Test
    fun `a turned building fills its plot exactly`() {
        for (plot in Plot.entries.filter { !it.isYard && it.area.width != it.area.depth }) {
            // The gate isn't as big as the others.
            val (width, depth) = if (plot == Plot.GATE) 11 to 2 else 12 to 15
            val spots = (0..<width).flatMap { x -> (0..<depth).map { z -> Turn.of(plot.area).place(x, z, width, depth) } }.toSet()
            val area = plot.area
            assertEquals((0..<area.width).flatMap { x -> (0..<area.depth).map { z -> x to z } }.toSet(), spots, plot.name)
        }
    }

    @Test
    fun `the front ends up on the camp's side`() {
        // The middle of the front, at z 0.
        assertEquals(0, Turn.COUNTERCLOCKWISE.place(6, 0, 12, 15).first, "east of the camp it's the west side")
        assertEquals(14, Turn.CLOCKWISE.place(6, 0, 12, 15).first, "west of the camp it's the east side")
        assertEquals(14, Turn.HALF.place(6, 0, 12, 15).second, "north of the camp it's the south side")
    }
}
