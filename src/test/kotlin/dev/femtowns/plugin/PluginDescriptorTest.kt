package dev.femtowns.plugin

import org.bukkit.configuration.file.YamlConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PluginDescriptorTest {
    private val descriptor = checkNotNull(javaClass.classLoader.getResourceAsStream("paper-plugin.yml")).reader().use(YamlConfiguration::loadConfiguration)

    @Test
    fun `runs on 26_3 and Folia, and staff commands are off by default`() {
        assertEquals("26.3", descriptor.getString("api-version"))
        assertTrue(descriptor.getBoolean("folia-supported"))
        assertEquals("false", descriptor.getString("permissions.femtowns.admin.default"))
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(descriptor.getString("version").orEmpty()))
    }

    /** Without join-classpath their classes can't be found, and Bedrock players silently get chest menus. */
    @Test
    fun `only Floodgate is required, and the classes of other plugins can be reached`() {
        for (name in listOf("Lands", "floodgate", "Geyser-Spigot", "Vault")) {
            val section = checkNotNull(descriptor.getConfigurationSection("dependencies.server.$name")) { "$name isn't there" }
            assertEquals("BEFORE", section.getString("load"), name)
            // Geyser runs on the proxy, so requiring it would keep FemTowns from starting on the SMP.
            assertEquals(name == "floodgate", section.getBoolean("required"), name)
            assertTrue(section.getBoolean("join-classpath"), name)
        }
    }
}
