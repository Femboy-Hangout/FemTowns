package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandInTest {
    private val start = HandIn(mapOf("logs" to 256, "diamond" to 32))

    @Test
    fun `it never takes more than what's missing`() {
        val almost = start.with("logs", 250)
        assertEquals(6, almost.takes("logs", 64))
        assertEquals(3, almost.takes("logs", 3))
        assertEquals(0, almost.with("logs", 6).takes("logs", 64))
        assertFailsWith<IllegalArgumentException> { almost.with("logs", 7) }
        assertFailsWith<IllegalArgumentException> { almost.with("logs", -1) }
    }

    @Test
    fun `things it doesn't ask for are left alone`() = assertEquals(0, start.takes("dirt", 64))

    @Test
    fun `the bar only says 100 when everything is there`() {
        assertEquals(0, start.percent)
        assertEquals(50, start.with("logs", 256).percent)
        val nearly = start.with("logs", 255).with("diamond", 32)
        assertEquals(99, nearly.percent)
        assertFalse(nearly.isComplete)
        assertTrue(nearly.with("logs", 1).isComplete)
        assertEquals(100, nearly.with("logs", 1).percent)
    }
}
