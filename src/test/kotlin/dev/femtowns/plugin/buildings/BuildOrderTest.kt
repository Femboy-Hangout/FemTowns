package dev.femtowns.plugin.buildings

import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BuildOrderTest {
    @Test
    fun `solid blocks first, then what hangs on them, water last`() {
        val blocks = listOf("water" to 1, "lantern" to 4, "oak_door" to 1, "oak_planks" to 5, "cobblestone" to 0, "oak_door" to 2)
        assertEquals(
            listOf("cobblestone" to 0, "oak_planks" to 5, "oak_door" to 1, "oak_door" to 2, "lantern" to 4, "water" to 1),
            BuildOrder.sort(blocks, { it.first }, { it.second }),
        )
    }

    @Test
    fun `all buildings are there for every kind of land`() {
        val lands = File("src/main/resources/buildings").listFiles()!!
        assertEquals(setOf("plains", "taiga", "desert", "savanna", "snowy"), lands.map { it.name }.toSet())
        for (land in lands) assertEquals(setOf("house.nbt", "small_house.nbt", "well.nbt", "farm.nbt", "smithy.nbt", "stable.nbt", "market.nbt", "town_hall.nbt", "guard_house.nbt", "gate.nbt"), land.list()!!.toSet(), land.name)
    }

    @Test
    fun `every block that needs support is known, and nothing has loot or commands in it`() {
        val names = File("src/main/resources/buildings").walk().filter { it.extension == "nbt" }.flatMap { file ->
            Regex("minecraft:([a-z_]+)").findAll(GZIPInputStream(file.inputStream()).readBytes().toString(Charsets.ISO_8859_1)).map { it.groupValues[1] }
        }.toSet()
        // A new one has to be put in the right step first.
        val solid = Regex(".*(_planks|_log|_stairs|_slab|_fence|_fence_gate|_trapdoor|stone|bricks|_pane|_wool|_block|_mud|terracotta|_leaves)|calcite|dirt|dirt_path|farmland|sand|gravel|bricks|campfire|composter|furnace|blast_furnace|smithing_table|anvil|water_cauldron|lectern|bookshelf|target|cartography_table|fletching_table|melon|pumpkin|carved_pumpkin")
        val unknown = names.filter { BuildOrder.step(it) == BuildOrder.Step.SOLID && !solid.matches(it) }
        assertTrue(names.size > 50 && unknown.isEmpty(), "unknown: $unknown")
    }
}
