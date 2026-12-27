package dev.femtowns.plugin.lands

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LandNamesTest {
    private fun first(name: String) = LandNames.candidates(name).first()

    @Test
    fun `java and bedrock names`() {
        assertEquals("Alex_Town", first("Alex"))
        assertEquals("Alex_Town", first(".Alex"))
        assertEquals("Alex_the_Great_Town", first("*Alex the Great"))
        assertEquals("Player_Town", first("名前"))
    }

    @Test
    fun `every name fits the Lands rules`() {
        for (player in listOf("a", "x".repeat(40), ". .", "ab cd")) {
            val names = LandNames.candidates(player).toList()
            assertEquals(names.size, names.toSet().size)
            assertTrue(names.all { it.matches(Regex("[A-Za-z0-9_]{5,24}")) }, names.toString())
        }
    }

    @Test
    fun `a town is 25 chunks around the middle`() {
        val chunks = TownArea.chunks(ChunkPos(-3, 7))
        assertEquals(25, chunks.toSet().size)
        assertTrue(ChunkPos(-5, 5) in chunks && ChunkPos(-1, 9) in chunks)
    }
}
