package dev.femtowns.plugin.residents

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MountTest {
    private val monday = LocalDate.of(2027, 1, 4)

    @Test
    fun `a better stall has a better horse, and none is better than the game's`() {
        for (town in 1..200) {
            val (simple, good, best) = Mount.STALLS.map { Mount.of(town, monday, it) }
            assertTrue(simple.speed < good.speed && good.speed < best.speed && best.speed <= 0.3375, "$town")
            assertTrue(simple.health <= good.health && good.health < best.health && best.health <= 30, "$town")
            assertTrue(simple.jump <= good.jump && good.jump < best.jump && best.jump <= 1.0, "$town")
        }
    }

    @Test
    fun `the same all week, and different after that and in other towns`() {
        assertEquals(Mount.of(3, monday, 2), Mount.of(3, monday, 2))
        assertTrue((0..29L).map { Mount.of(3, monday.plusWeeks(it), 1) }.toSet().size > 25)
        assertTrue((1..30).map { Mount.of(it, monday, 1) }.toSet().size > 25)
        assertTrue((1..200).map { Mount.of(it, monday, 1).colour }.toSet().size == 7, "Every colour comes by")
    }

    @Test
    fun `what's on the item is what comes out`() {
        val mount = Mount.of(5, monday, 3)
        assertEquals(mount, Mount.read(mount.write()))
        for (nonsense in listOf("", "BROWN;NONE;20;0.2", "PINK;NONE;20;0.2;0.5")) assertNull(Mount.read(nonsense))
    }

    @Test
    fun `the best one in the game, in numbers people know`() {
        val best = Mount(org.bukkit.entity.Horse.Color.BLACK, org.bukkit.entity.Horse.Style.NONE, 30, 0.3375, 1.0)
        assertEquals(listOf("15.0", "14.2", "5.3"), listOf(best.hearts, best.blocksPerSecond, best.height))
    }
}
