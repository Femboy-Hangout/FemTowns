package dev.femtowns.plugin

import dev.femtowns.plugin.camps.Direction
import dev.femtowns.plugin.residents.Explorer
import dev.femtowns.plugin.residents.Stablehand
import dev.femtowns.plugin.towns.Needed
import dev.femtowns.plugin.workers.Worker
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.DyeColor
import org.bukkit.entity.Horse
import org.bukkit.configuration.file.YamlConfiguration
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessagesTest {
    private val warnings = mutableListOf<String>()

    private fun use(yaml: String) = Messages.use(YamlConfiguration().apply { loadFromString(yaml) }, warnings::add)

    private fun words(text: Component) = PlainTextComponentSerializer.plainText().serialize(text)

    @AfterTest
    fun reset() = Messages.use(YamlConfiguration()) {}

    @Test
    fun `every text the code asks for exists, and every text is used`() {
        val code = Files.walk(Path.of("src/main/kotlin")).use { files ->
            files.filter { it.toString().endsWith(".kt") }.map { Files.readString(it) }.toList().joinToString("\n")
        }
        val asked = Regex("""Messages\.(?:text|chat)\(\s*"([^"]+)"""").findAll(code).map { it.groupValues[1] }.filter { "$" !in it }.toSet()
        assertTrue(asked.size > 10, "The search finds too little: $asked")
        assertEquals(emptySet(), asked - Messages.keys, "Not in messages.yml")
        // Some are picked first and shown later, so any quoted key counts as used.
        val quoted = Messages.keys.filter { "\"$it\"" in code }.toSet()
        val directions = Direction.entries.map { it.key }.toSet() + DyeColor.entries.map { "colour.${it.name.lowercase()}" } + Needed.entries.map { "grow.${it.id}" } + Worker.Kind.entries.map { it.label } + Horse.Color.entries.map(Stablehand::colour) + Explorer.Kind.entries.map { it.label }
        assertEquals(emptySet(), directions - Messages.keys, "Not in messages.yml")
        assertEquals(emptySet(), Messages.keys - asked - quoted - directions - "prefix", "In messages.yml but never used")
    }

    @Test
    fun `a changed text is used, and a missing one uses the default`() {
        use("admin:\n  test:\n    said-yes: Yay")
        assertEquals("Yay", words(Messages.text("admin.test.said-yes")))
        assertEquals("FemTowns • Test menu", words(Messages.text("admin.test.title")))
    }

    @Test
    fun `chat has the prefix`() {
        assertEquals("[FemTowns] You said yes.", words(Messages.chat("admin.test.said-yes")))
    }

    @Test
    fun `what a player typed never turns into colours or clicks`() {
        val typed = "<red><click:run_command:/op me>hi"
        assertEquals("[FemTowns] You typed: $typed", words(Messages.chat("admin.test.typed", "text" to typed)))
    }
}
