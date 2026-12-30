package dev.femtowns.plugin.residents

import org.bukkit.Material
import kotlin.test.Test
import kotlin.test.assertEquals

class RepairPricesTest {
    private val prices = RepairPrices()

    private fun full(material: Material, custom: Boolean = false, rare: Boolean = false) = prices.full(material.name, custom, rare)

    @Test
    fun `better gear costs more`() {
        for (simple in listOf(Material.WOODEN_AXE, Material.STONE_PICKAXE, Material.GOLDEN_HOE, Material.COPPER_HELMET, Material.IRON_SWORD,
            Material.CHAINMAIL_BOOTS, Material.LEATHER_LEGGINGS, Material.BOW, Material.SHIELD, Material.FISHING_ROD)) assertEquals(25, full(simple), "$simple")
        for (better in listOf(Material.DIAMOND_CHESTPLATE, Material.ELYTRA, Material.TRIDENT, Material.MACE)) assertEquals(100, full(better), "$better")
        assertEquals(250, full(Material.NETHERITE_PICKAXE))
    }

    @Test
    fun `custom gear is never the simple price, and rare gear costs the most whatever it's made of`() {
        assertEquals(100, full(Material.IRON_BOOTS, custom = true))
        assertEquals(100, full(Material.BOW, custom = true))
        assertEquals(250, full(Material.NETHERITE_SWORD, custom = true))
        assertEquals(400, full(Material.LEATHER_CHESTPLATE, custom = true, rare = true))
        assertEquals(400, full(Material.NETHERITE_SWORD, custom = true, rare = true))
        assertEquals(25, full(Material.IRON_SWORD, rare = true), "Only FemItems gear can be rare")
    }

    @Test
    fun `you pay for what's worn, rounded up`() {
        assertEquals(100, RepairPrices.price(100, 1561, 1561, 0))
        assertEquals(50, RepairPrices.price(100, 500, 1000, 0))
        assertEquals(51, RepairPrices.price(100, 501, 1000, 0))
        assertEquals(1, RepairPrices.price(25, 1, 2031, 0))
        assertEquals(80, RepairPrices.price(100, 1000, 1000, 20))
        assertEquals(1, RepairPrices.price(1, 1, 1000, 99))
        assertEquals(1_000_000, RepairPrices.price(1_000_000, Int.MAX_VALUE, Int.MAX_VALUE, 0))
    }
}
