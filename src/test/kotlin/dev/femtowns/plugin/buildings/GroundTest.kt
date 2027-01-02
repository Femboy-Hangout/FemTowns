package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GroundTest {
    @Test
    fun `flat ground stays as it is`() {
        assertTrue(Ground.column(70, 70, 11).foundation.isEmpty())
        assertEquals(70..80, Ground.column(70, 70, 11).dig)
    }

    @Test
    fun `on a slope it digs in on one side and gets a foundation on the other`() {
        assertEquals(67..69, Ground.column(66, 70, 11).foundation)
        assertTrue(Ground.column(74, 70, 11).foundation.isEmpty())
    }

    @Test
    fun `a hill above the roof is cleared too`() = assertEquals(74..90, Ground.column(90, 74, 11).dig)

    @Test
    fun `in a lake it gets stone down to the bottom but not endlessly`() {
        assertEquals(56..61, Ground.column(55, 62, 11).foundation)
        assertEquals(50..61, Ground.column(20, 62, 11).foundation)
    }
}
