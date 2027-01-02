package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YardMarksTest {
    private val yards = Plot.entries.filter { it.isYard }

    @Test
    fun `a post for every corner, and the one closest to the fire comes first`() {
        assertEquals(listOf(17 to 17, 32 to 32), YardMarks.posts(Plot.FIRST_YARD).map { it.first() }.let { listOf(it.first(), it.last()) })
        assertEquals(listOf(-17 to -17, -32 to -32), YardMarks.posts(Plot.SECOND_YARD).map { it.first() }.let { listOf(it.first(), it.last()) })
    }

    @Test
    fun `everything stays inside the yard and two posts never want the same spot`() {
        for (yard in yards) {
            val spots = YardMarks.posts(yard).flatten()
            assertEquals(spots.size, spots.toSet().size)
            for ((x, z) in spots) {
                assertTrue(yard.area.contains(x, z), "$yard $x $z")
                val signs = YardMarks.signs(yard, x, z)
                assertTrue(signs.isNotEmpty() && signs.all { yard.area.contains(it.first, it.second) } && x to z !in signs)
            }
        }
    }
}
