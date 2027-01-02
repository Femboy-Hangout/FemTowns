package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.lands.TownArea
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EarthworksTest {
    private val town = -Plot.REACH..Plot.REACH
    private val edge = Plot.REACH + Earthworks.SLOPE
    private val all = -edge..edge

    @Test
    fun `the whole town is as high as the campfire`() {
        for (now in listOf(40, 69, 70, 71, 120)) for (x in town) for (z in town) assertEquals(70, Earthworks.target(now, x, z, 70))
    }

    @Test
    fun `you can walk up the slope everywhere`() {
        for (hill in listOf(200, 0)) for (x in all) for (z in all) {
            if (Earthworks.room(x, z) == null) continue
            val here = Earthworks.target(hill, x, z, 70)
            for ((a, b) in listOf(x + 1 to z, x to z + 1)) if (Earthworks.room(a, b) != null)
                assertTrue(abs(here - Earthworks.target(hill, a, b, 70)) <= 1, "From $x $z to $a $b")
        }
    }

    @Test
    fun `it blends in a hill of eight, and leaves flat land alone`() {
        for (along in town) assertTrue(Earthworks.room(along, edge)!! >= 8, "$along")
        for (x in all) for (z in all) assertEquals(70, Earthworks.target(70, x, z, 70))
        assertEquals(95, Earthworks.target(95, edge + 1, 0, 70))
    }

    @Test
    fun `it never gets to land that someone else can claim`() {
        // The fire can stand on the first or the last block of its chunk.
        for (fire in 0..15) for (far in listOf(fire - edge, fire + edge)) assertTrue(abs(far shr 4) <= TownArea.RADIUS + TownArea.MARGIN)
    }

    @Test
    fun `a yard with a few holes wasn't used, one with a single torch was`() {
        assertTrue(Earthworks.Work(placed = 0, dug = 8).isNothing)
        assertFalse(Earthworks.Work(placed = 1, dug = 0).isNothing)
        assertFalse(Earthworks.Work(placed = 0, dug = 9).isNothing)
    }
}
