package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.storage.Database
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class BuildRegistryTest {
    @TempDir
    lateinit var folder: File

    @Test
    fun `heights and colours are the same after a restart`() {
        val saved = Database(folder).use { database ->
            val builds = BuildRegistry(database)
            assertEquals(Build(3), builds.of(3))
            builds.change(3) { it.copy(colour = "red") }.get()
            builds.change(3) { it.copy(stage = 2, spent = 3000, land = Land.TAIGA, levels = mapOf(Plot.HOUSE to 64, Plot.WELL to -12)) }.get()
        }
        Database(folder).use { database ->
            assertEquals(saved, BuildRegistry(database).of(3))
            assertEquals("red", saved.colour)
        }
    }

    @Test
    fun `an older database gets the new columns`() {
        Database(folder, Database.UPGRADES.take(2)).close()
        Database(folder).use { assertEquals(Build(1), BuildRegistry(it).of(1)) }
    }

    @Test
    fun `taking over houses costs what they cost`() {
        val normal = Settings.Claim(money = 500, bread = 16)
        assertEquals(normal, Build(1).claimPrice(normal))
        assertEquals(Settings.Claim(money = 3000, bread = 16), Build(1, stage = 2, spent = 3000).claimPrice(normal))
    }

    @Test
    fun `a planned clearing is still planned after a restart`() {
        val by = UUID.randomUUID(); val helpers = setOf(UUID.randomUUID(), UUID.randomUUID())
        Database(folder).use { database -> BuildRegistry(database).change(4) { it.copy(stage = 2, clearing = Build.Clearing(123_456, by, helpers)) }.get() }
        Database(folder).use { database ->
            val builds = BuildRegistry(database)
            assertEquals(Build.Clearing(123_456, by, helpers), builds.of(4).clearing)
            assertEquals(listOf(4), builds.clearing().map { it.camp })
            builds.change(4) { it.copy(clearing = null) }.get()
        }
        Database(folder).use { assertEquals(null, BuildRegistry(it).of(4).clearing) }
    }

    @Test
    fun `a yard gets its posts once, and again after it was cleared`() {
        Database(folder).use { database ->
            val builds = BuildRegistry(database)
            for (yard in listOf(Plot.FIRST_YARD, Plot.SECOND_YARD)) builds.saveGround(5, yard) { byteArrayOf(1) }.get()
            builds.saveMarked(5, Plot.FIRST_YARD).get()
            assertEquals(setOf(Plot.FIRST_YARD), builds.marked(5))
        }
        Database(folder).use { database ->
            val builds = BuildRegistry(database)
            assertEquals(setOf(Plot.FIRST_YARD), builds.marked(5))
            builds.forgetMarked(5).get()
            assertEquals(emptySet(), builds.marked(5))
        }
        Database(folder).use { assertEquals(emptySet(), BuildRegistry(it).marked(5)) }
    }

    @Test
    fun `the first copy of a yard is the one that counts`() {
        Database(folder).use { database ->
            val builds = BuildRegistry(database)
            assertEquals(null, builds.ground(5, Plot.FIRST_YARD).get())
            builds.saveGround(5, Plot.FIRST_YARD) { byteArrayOf(1, 2) }.get()
            builds.saveGround(5, Plot.FIRST_YARD) { byteArrayOf(9) }.get()
        }
        Database(folder).use { database ->
            val builds = BuildRegistry(database)
            assertEquals(setOf(Plot.FIRST_YARD), builds.copies(5))
            assertEquals(listOf<Byte>(1, 2), builds.ground(5, Plot.FIRST_YARD).get()?.toList())
        }
    }
}
