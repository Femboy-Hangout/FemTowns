package dev.femtowns.plugin.camps

import dev.femtowns.plugin.storage.Database
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CampTest {
    @TempDir
    lateinit var folder: File
    private val world = UUID.randomUUID()
    private val player = UUID.randomUUID()

    private fun <T> registry(test: (CampRegistry) -> T): T = Database(folder).use { test(CampRegistry(it) { error -> throw error }) }

    @Test
    fun `directions follow the compass`() {
        assertEquals(Direction.NORTH, Direction.of(0.0, -100.0))
        assertEquals(Direction.EAST, Direction.of(100.0, 5.0))
        assertEquals(Direction.SOUTH, Direction.of(-5.0, 100.0))
        assertEquals(Direction.WEST, Direction.of(-100.0, 0.0))
        assertEquals(Direction.NORTH_WEST, Direction.of(-100.0, -100.0))
        assertEquals(Direction.SOUTH_EAST, Direction.of(100.0, 100.0))
    }

    @Test
    fun `distances are rough`() {
        assertNull(Rough.distance(100.0))
        assertEquals(500, Rough.distance(260.0))
        assertEquals(1500, Rough.distance(1420.0))
    }

    @Test
    fun `a slope is steep, a few trees aren't`() {
        assertEquals(0, Rough.steepness(List(165) { 64 } + List(4) { 72 }))
        assertEquals(1, Rough.steepness(List(80) { 64 } + List(89) { 65 }))
        assertTrue(Rough.steepness(List(169) { 60 + it / 13 }) > 8)
    }

    @Test
    fun `hills are fine for a camp, a mountain isn't`() {
        // A hill of eighteen along one side of nine, and a town halfway up a mountain.
        assertTrue(CampSpots.steep(List(72) { 3 } + List(9) { 18 }) <= CampSpots.MOST_STEEP)
        assertTrue(CampSpots.steep(List(81) { (it / 9 - 4) * 8 }) > CampSpots.MOST_STEEP)
        assertTrue(CampSpots.steep(List(50) { 0 } + List(31) { -30 }) > CampSpots.MOST_STEEP)
    }

    @Test
    fun `a camp told about many times is one camp, also after a restart`() {
        registry { camps -> repeat(4) { camps.note(world, 100, -200) }; assertEquals(1, camps.inWorld(world).size) }
        registry { camps ->
            camps.note(world, 100, -200)
            val other = camps.note(world, 5000, 0)
            assertEquals(listOf(1, 2), camps.inWorld(world).map { it.id })
            assertEquals(2, other.id)
        }
    }

    @Test
    fun `only one player finds it first`() {
        registry { camps ->
            val id = camps.note(world, 0, 0).id
            camps.setHeight(id, 70)
            assertTrue(camps.found(id, player))
            assertFalse(camps.found(id, UUID.randomUUID()))
        }
        registry { camps -> assertEquals(Camp(1, world, 0, 0, 70, player), camps.get(1)) }
    }

    @Test
    fun `the camp and a few blocks around it are protected, on both sides of zero`() = registry { camps ->
        camps.note(world, -3, 5)
        for ((x, z) in listOf(-3 to 5, -15 to 5, 9 to 17, 9 to -7)) assertNotNull(camps.at(world, x, z), "$x $z")
        for ((x, z) in listOf(-16 to 5, 10 to 5, -3 to 18)) assertNull(camps.at(world, x, z), "$x $z")
        assertNull(camps.at(UUID.randomUUID(), -3, 5))
    }

    @Test
    fun `a removed camp is gone for good, but never noted again`() {
        registry { camps ->
            val id = camps.note(world, 0, 0).id
            assertTrue(camps.remove(id))
            assertFalse(camps.remove(id))
            assertFalse(camps.found(id, player))
        }
        registry { camps ->
            camps.note(world, 0, 0)
            assertEquals(emptyList(), camps.inWorld(world))
            assertNull(camps.at(world, 0, 0))
        }
    }

    @Test
    fun `the land a town needs is five by five chunks`() {
        val camp = Camp(1, world, 8, 8)
        assertTrue(camp.needsChunk(2, -2, 2))
        assertFalse(camp.needsChunk(3, 0, 2))
    }
}
