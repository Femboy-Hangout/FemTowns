package dev.femtowns.plugin.buildings

import kotlin.test.Test
import kotlin.test.assertEquals

class YardCopyTest {
    private fun block(x: Int, y: Int, z: Int) = when {
        y == 63 -> "minecraft:grass_block[snowy=false]"
        y > 63 -> if (x == 3 && z == 5) "minecraft:oak_log[axis=y]" else YardCopy.AIR
        else -> "minecraft:stone_${(x * 7 + z * 13 + y) and 31}"
    }

    @Test
    fun `every block is the same after saving it`() {
        val bytes = YardCopy.make(-64, 70, 16, 12, ::block).write()
        val copy = YardCopy.read(bytes)
        for (y in -64..70) for (x in 0 until 16) for (z in 0 until 12) assertEquals(block(x, y, z), copy.at(x, y, z), "$x $y $z")
        assertEquals(70, copy.top)
        assertEquals(YardCopy.AIR, copy.at(3, 71, 5), "Above it there was nothing")
        assertEquals(YardCopy.AIR, copy.at(3, -65, 5), "Below it there was nothing")
    }

    @Test
    fun `ore that was mined doesn't come back`() {
        assertEquals("minecraft:stone", YardCopy.instead("minecraft:diamond_ore"))
        assertEquals("minecraft:deepslate", YardCopy.instead("minecraft:deepslate_redstone_ore[lit=false]"))
        assertEquals("minecraft:stone", YardCopy.instead("minecraft:raw_iron_block"))
        assertEquals("minecraft:stone_bricks", YardCopy.instead("minecraft:stone_bricks"))
    }
}
