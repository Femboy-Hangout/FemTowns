package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GroundTest {
    @Test
    fun `flat ground stays as it is`() {
        val level = Ground.level(List(180) { 70 }, camp = 70)
        assertEquals(70, level)
        assertTrue(Ground.column(70, level, 11).foundation.isEmpty())
        assertEquals(70..80, Ground.column(70, level, 11).dig)
    }

    @Test
    fun `on a slope it digs in on one side and gets a foundation on the other`() {
        val level = Ground.level((66..74).toList(), camp = 71)
        assertEquals(70, level)
        assertEquals(67..69, Ground.column(66, level, 11).foundation)
        assertTrue(Ground.column(74, level, 11).foundation.isEmpty())
    }

    @Test
    fun `one tall rock or hole doesn't lift or sink the house`() {
        assertEquals(70, Ground.level(List(170) { 70 } + List(10) { 95 }, camp = 70))
        assertEquals(70, Ground.level(List(170) { 70 } + List(10) { 40 }, camp = 70))
    }

    @Test
    fun `it never stands far above or below the camp`() {
        assertEquals(74, Ground.level(List(9) { 90 }, camp = 70))
        assertEquals(66, Ground.level(List(9) { 50 }, camp = 70))
    }

    @Test
    fun `a hill above the roof is cleared too`() = assertEquals(74..90, Ground.column(90, 74, 11).dig)

    @Test
    fun `in a lake it stands on the surface, with stone down to the bottom but not endlessly`() {
        val level = Ground.level(List(9) { 62 }, camp = 63)
        assertEquals(62, level)
        assertEquals(56..61, Ground.column(55, level, 11).foundation)
        assertEquals(50..61, Ground.column(20, level, 11).foundation)
    }
}
