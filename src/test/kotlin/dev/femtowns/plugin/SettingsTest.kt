package dev.femtowns.plugin

import org.bukkit.configuration.file.YamlConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsTest {
    private val warnings = mutableListOf<String>()

    private fun read(yaml: String) = Settings.read(YamlConfiguration().apply { loadFromString(yaml) }, warnings::add)

    private fun bundled() = checkNotNull(javaClass.classLoader.getResource(Settings.FILE)).readText()

    @Test
    fun `the bundled file has the same defaults as the code`() {
        assertEquals(Settings(), read(bundled()))
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `an empty file uses the defaults without complaining`() {
        assertEquals(Settings(), read(""))
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `settings are used`() {
        val settings = read("bedrock-forms: false\ntowns:\n  per-player: 2")
        assertEquals(false, settings.bedrockForms)
        assertEquals(2, settings.towns.perPlayer)
        assertEquals(3, settings.towns.helpers)
    }

    @Test
    fun `nonsense uses the default and is reported`() {
        val settings = read("bedrock-forms: maybe\ntowns:\n  playtime-hours: -1\n  helpers: lots\n  per-player: 1.5")
        assertEquals(Settings(), settings)
        assertEquals(4, warnings.size)
        for (key in listOf("bedrock-forms", "towns.playtime-hours", "towns.helpers", "towns.per-player")) {
            assertTrue(warnings.any { "'$key'" in it }, "$key isn't in $warnings")
        }
    }

    @Test
    fun `missing settings are reported by name`() {
        val live = YamlConfiguration().apply { loadFromString("towns:\n  helpers: 3") }
        val jar = YamlConfiguration().apply { loadFromString(bundled()) }
        MissingKeys.check(Settings.FILE, "plugins/FemTowns/config.yml", live, jar, false, warnings::add)
        assertTrue(warnings.any { "'towns.per-player'" in it }, "$warnings")
        assertTrue(warnings.any { "'bedrock-forms'" in it }, "$warnings")
    }
}
