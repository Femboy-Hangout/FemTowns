package dev.femtowns.plugin

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * The texts from messages.yml. A text that's missing or broken there uses the jar's copy, so no message ever goes
 * missing. What's filled in (names, numbers) is never read as MiniMessage, so a player can't put colours or clicks in
 * a message through their town's name. Safe from any thread.
 */
object Messages {
    const val FILE = "messages.yml"
    private val mini = MiniMessage.miniMessage()

    private val bundled: Map<String, String> = run {
        val stream = Messages::class.java.classLoader.getResourceAsStream(FILE) ?: error("$FILE is missing from the jar")
        texts(InputStreamReader(stream, StandardCharsets.UTF_8).use(YamlConfiguration::loadConfiguration))
    }

    @Volatile
    private var current: Map<String, String> = bundled

    val keys: Set<String> get() = bundled.keys

    /** Uses the texts in [yaml] from now on. Broken ones are told to [warn] and keep their default. */
    fun use(yaml: ConfigurationSection, warn: (String) -> Unit) {
        val merged = bundled.toMutableMap()
        for ((key, text) in texts(yaml)) {
            if (key !in bundled) continue
            if (runCatching { mini.deserialize(text) }.isSuccess) merged[key] = text
            else warn("[$FILE] '$key' isn't valid MiniMessage - using the default text.")
        }
        current = merged
    }

    /** The text on its own, for menus. Values can be a Component or anything else, which is shown as plain text. */
    fun text(key: String, vararg values: Pair<String, Any>): Component = render(listOf(key), values)

    /** The text with the FemTowns prefix, for chat. */
    fun chat(key: String, vararg values: Pair<String, Any>): Component = render(listOf("prefix", key), values)

    private fun render(keys: List<String>, values: Array<out Pair<String, Any>>): Component {
        val fill = TagResolver.resolver(values.map { (name, value) ->
            if (value is Component) Placeholder.component(name, value) else Placeholder.unparsed(name, value.toString())
        })
        val texts = current
        return try {
            mini.deserialize(keys.joinToString("") { texts.getValue(it) }, fill)
        } catch (_: RuntimeException) {
            mini.deserialize(keys.joinToString("") { bundled.getValue(it) }, fill)
        }
    }

    private fun texts(yaml: ConfigurationSection): Map<String, String> =
        yaml.getKeys(true).filter { yaml.isString(it) }.associateWith { yaml.getString(it)!! }
}
