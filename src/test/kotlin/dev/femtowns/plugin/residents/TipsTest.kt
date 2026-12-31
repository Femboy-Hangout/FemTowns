package dev.femtowns.plugin.residents

import dev.femtowns.plugin.storage.Database
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TipsTest {
    @TempDir
    lateinit var folder: File
    private val alex = UUID(0, 1)
    private val robin = UUID(0, 2)

    @Test
    fun `a town never gives the same place twice, and you can hear yours again`() {
        Database(folder).use { database ->
            val tips = Tips(database)
            tips.add(1, alex, "igloo", 100, -200, 5).get()
            assertNull(tips.add(1, robin, "igloo", 100, -200, 6).get())
            assertEquals("igloo", tips.add(2, robin, "igloo", 100, -200, 7).get()?.kind, "Another town can")
            val unpaid = tips.add(1, alex, "camp", 900, 900, 8).get()!!
            tips.remove(unpaid).get()
        }
        Database(folder).use { database ->
            val tips = Tips(database)
            assertEquals(100 to -200, tips.last(alex)?.let { it.x to it.z })
            assertTrue(tips.isGiven(1, 100, -200) && !tips.isGiven(1, 900, 900))
            assertEquals(3, tips.add(1, robin, "camp", 1, 1, 9).get()?.id)
        }
    }

    @Test
    fun `the search looks in every square once, the nearest first`() {
        for (spacing in Explorer.Kind.entries.map { it.spacing }.toSet()) {
            val squares = StructureSearch.squares(-37, 12, spacing, 5000)
            val seen = squares.map { (x, z) -> Math.floorDiv(x, spacing) to Math.floorDiv(z, spacing) }
            assertEquals(seen.size, seen.toSet().size)
            for (x in -312..312 step 13) for (z in -312..312 step 13) {
                if (hypot(x * 16.0, z * 16.0) <= 5000) assertTrue(Math.floorDiv(x - 37, spacing) to Math.floorDiv(z + 12, spacing) in seen, "$spacing misses $x $z")
            }
            val far = squares.map { (x, z) -> hypot(x + 37.0, z - 12.0) }
            assertEquals(far.sorted(), far)
        }
    }
}
