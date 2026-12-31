package dev.femtowns.plugin.residents

import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GoodsTest {
    private val all = (1..20).map { Good("good$it", listOf(Material.STONE, Material.DIRT), 1, 10, rare = false) } + (1..5).map { Good("rare$it", listOf(Material.SPONGE), 1, 500, rare = true) }
    private val goods = Goods(all = all)
    private val monday = LocalDate.of(2027, 1, 4)

    @Test
    fun `a week starts on Monday`() {
        for (day in 4..10) assertEquals(monday, Goods.monday(LocalDate.of(2027, 1, day)))
        assertEquals(LocalDate.of(2027, 1, 11), Goods.monday(LocalDate.of(2027, 1, 11)))
    }

    @Test
    fun `a town keeps its goods all week, and growing only adds one`() {
        for (town in 1..50) {
            val camp = goods.offers(town, monday, 1)
            assertEquals(camp, Goods(all = all.reversed()).offers(town, monday, 1), "The order in the file doesn't matter")
            assertEquals(3, camp.size)
            assertEquals(3, camp.map { it.good.id }.toSet().size, "Something twice")
            assertEquals(camp, goods.offers(town, monday, 2).take(3))
            val market = goods.offers(town, monday, 4)
            assertEquals(7, market.size)
            assertEquals(listOf(true), market.map { it.good.rare }.filter { it })
            assertEquals(goods.offers(town, monday, 3), market.take(5))
        }
    }

    @Test
    fun `towns and weeks are different, and everything gets its turn`() {
        val towns = (1..40).map { town -> goods.offers(town, monday, 1).map { it.good.id }.toSet() }
        assertTrue(towns.toSet().size > 30, "${towns.toSet().size} different ones of 40")
        val weeks = (0..39L).map { week -> goods.offers(3, monday.plusWeeks(week), 4) }
        assertTrue(weeks.map { offers -> offers.map { it.good.id }.toSet() }.toSet().size > 30)
        assertEquals(all.map { it.id }.toSet(), weeks.flatten().map { it.good.id }.toSet())
        assertEquals(setOf(Material.STONE, Material.DIRT), weeks.flatten().filter { !it.good.rare }.map { it.item }.toSet())
    }

    @Test
    fun `everything in the file has an item that exists`() {
        val yaml = YamlConfiguration.loadConfiguration(File("src/main/resources/trades.yml"))
        val names = listOf("goods", "rare").flatMap { list -> yaml.getConfigurationSection(list)!!.getKeys(false).flatMap { yaml.getStringList("$list.$it.item").ifEmpty { listOf(yaml.getString("$list.$it.item")!!) } } }
        assertEquals(emptyList(), names.filter { Material.matchMaterial(it) == null })
        assertEquals(27, yaml.getConfigurationSection("goods")!!.getKeys(false).size)
        assertEquals(6, yaml.getConfigurationSection("rare")!!.getKeys(false).size)
    }
}
