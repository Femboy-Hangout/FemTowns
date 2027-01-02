package dev.femtowns.plugin.live

import kotlin.test.Test
import kotlin.test.assertEquals

class DropsTest {
    private fun drop(plot: String, count: Int, item: String, x: Int = 5) = "2: $plot dropped $count $item at $x 70 20"

    @Test
    fun `a bit of grass and leaves are fine`() {
        assertEquals(emptyList(), Drops.mistakes(listOf(drop("SECOND_HOUSE", 1, "wheat_seeds"), drop("WELL", 2, "wheat_seeds"))))
        assertEquals(emptyList(), Drops.mistakes(listOf(drop("HOUSE", 9, "oak_sapling"), drop("HOUSE", 1, "stick"), drop("FARM", 1, "apple"))))
    }

    @Test
    fun `seeds at the farm are its wheat`() {
        val farm = drop("FARM", 1, "wheat_seeds")
        assertEquals(listOf(farm), Drops.mistakes(listOf(farm, drop("WELL", 1, "wheat_seeds"))))
    }

    @Test
    fun `many seeds are wrong, in one pile or apart`() {
        val pile = listOf(drop("WELL", 4, "wheat_seeds"))
        assertEquals(pile, Drops.mistakes(pile))
        val apart = (1..4).map { drop("WELL", 1, "wheat_seeds", x = it) }
        assertEquals(apart, Drops.mistakes(apart))
        val sameBlock = List(4) { drop("WELL", 1, "wheat_seeds") }
        assertEquals(sameBlock, Drops.mistakes(sameBlock))
    }

    @Test
    fun `everything else stays wrong`() {
        val wrong = listOf(drop("HOUSE", 1, "torch"), drop("HOUSE", 1, "wheat"), drop("HOUSE", 1, "beetroot_seeds"), "2: HOUSE 5 70 20 is air, not oak_planks", "2: HOUSE 5 70 20 wheat would drop off")
        assertEquals(wrong, Drops.mistakes(wrong + drop("WELL", 1, "wheat_seeds")))
    }
}
