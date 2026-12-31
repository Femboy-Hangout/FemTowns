package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.lands.ChunkPos
import dev.femtowns.plugin.lands.TownArea
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LayoutTest {
    @Test
    fun `plots never touch each other or the camp`() {
        val all = Plot.entries.map { it.name to it.area } + ("CAMP" to Plot.CAMP)
        for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) {
            // The houses reach up to the gate.
            assertTrue(!a.second.isCloserThan(if (Plot.GATE.name in listOf(a.first, b.first)) 0 else 2, b.second), "${a.first} and ${b.first} are too close")
        }
    }

    @Test
    fun `every plot is on the town's land, wherever the fire is in its chunk`() {
        for (fireX in -16..15) for (fireZ in -16..15) {
            val land = TownArea.chunks(ChunkPos(fireX shr 4, fireZ shr 4)).toSet()
            for (plot in Plot.entries) for (dx in listOf(plot.area.x.first, plot.area.x.last)) for (dz in listOf(plot.area.z.first, plot.area.z.last)) {
                assertTrue(ChunkPos(fireX + dx shr 4, fireZ + dz shr 4) in land, "$plot sticks out with the fire at $fireX $fireZ")
            }
        }
    }

    @Test
    fun `yards are 16 x 16, one from Homestead and two from Township`() {
        for (yard in Plot.entries.filter { it.isYard }) assertEquals(16 to 16, yard.area.width to yard.area.depth, yard.name)
        assertEquals(listOf(0, 1, 2, 2), (1..4).map { stage -> Plot.entries.count { it.isYard && it.stage <= stage } })
    }

    @Test
    fun `you can build in every block of your yard and nowhere else`() {
        for ((stage, blocks) in listOf(1 to 0, 2 to 256, 3 to 512, 4 to 512)) {
            assertEquals(blocks, (-60..60).sumOf { x -> (-60..60).count { z -> Plot.canBuild(stage, x, z) } }, "stage $stage")
        }
        assertTrue(Plot.canBuild(2, 17, 17) && !Plot.canBuild(2, 16, 17) && !Plot.canBuild(2, -20, -20))
    }

    @Test
    fun `an upgrade only adds plots that weren't used before`() {
        assertEquals(Plot.entries.toSet(), (2..4).flatMap(Plot::newIn).toSet())
        assertEquals(Plot.entries.size, (2..4).sumOf { Plot.newIn(it).size })
    }

    @Test
    fun `nothing moves in or out of a yard`() {
        assertTrue(Plot.canMove(2, 17, 20, 18, 20))
        assertTrue(!Plot.canMove(2, 17, 20, 16, 20), "out")
        assertTrue(!Plot.canMove(2, 16, 20, 17, 20), "in")
        assertTrue(!Plot.canMove(3, 17, 17, -17, -17), "to the other yard")
        assertTrue(!Plot.canMove(2, -20, -20, -21, -20), "a yard the town doesn't have yet")
    }
}

class LandTest {
    @Test
    fun `every place with a village has its own kind of house`() {
        val expected = mapOf("plains" to Land.PLAINS, "meadow" to Land.PLAINS, "cherry_grove" to Land.PLAINS, "desert" to Land.DESERT, "savanna" to Land.SAVANNA, "snowy_plains" to Land.SNOWY, "snowy_taiga" to Land.SNOWY, "taiga" to Land.TAIGA)
        assertEquals(expected, expected.keys.associateWith(Land::of))
    }
}
