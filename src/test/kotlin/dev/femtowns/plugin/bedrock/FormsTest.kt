package dev.femtowns.plugin.bedrock

import dev.femtowns.plugin.menus.Button
import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Pages
import dev.femtowns.plugin.menus.Screen
import dev.femtowns.plugin.menus.TextInput
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Material
import org.geysermc.cumulus.form.CustomForm
import org.geysermc.cumulus.form.Form
import org.geysermc.cumulus.form.ModalForm
import org.geysermc.cumulus.form.SimpleForm
import org.geysermc.cumulus.form.impl.FormDefinition
import org.geysermc.cumulus.form.impl.FormDefinitions
import kotlin.test.Test
import kotlin.test.assertEquals

/** Answers the forms with what a Bedrock client sends back. Null is closing the form. */
class FormsTest {
    private val happened = mutableListOf<String>()

    private fun answer(screen: Screen, response: String?): List<String> {
        happened.clear()
        val form = Forms.build(screen) { it() }
        FormDefinitions.instance().definitionFor<FormDefinition<Form, *, *>, Form>(form).handleFormResponse(form, response)
        return happened.toList()
    }

    private fun text(words: String) = Component.text(words, NamedTextColor.RED)

    private val choices = Choices(
        text("Title"), listOf(text("One"), text("Two")),
        listOf(
            Button(text("First"), Material.STONE, text("Hint")) { happened += "first" },
            Button(text("Second"), Material.STONE) { happened += "second" },
        ),
    )
    private val confirm = Confirm(text("Sure?"), emptyList(), text("Yes"), text("No"), onNo = { happened += "no" }) { happened += "yes" }

    private fun input(vararg lines: Component) =
        TextInput(text("Name"), lines.toList(), text("Town name"), start = "Old", maxLength = 8, onClose = { happened += "closed" }) { happened += "typed $it" }

    @Test
    fun `the button that's pressed is the one that runs`() {
        assertEquals(listOf("first"), answer(choices, "0"))
        assertEquals(listOf("second"), answer(choices, "1"))
        assertEquals(emptyList(), answer(choices, null))
    }

    @Test
    fun `pages, tools and back work in a form too`() {
        fun button(name: String) = Button(text(name), Material.STONE) { happened += name }
        val menu = Choices(text("Title"), emptyList(), listOf(button("a")), tools = listOf(button("tool")),
            pages = Pages(1, 3) { happened += "page $it" }, onBack = { happened += "back" })
        assertEquals(listOf("a", "page 2", "page 0", "tool", "back"), (0..4).flatMap { answer(menu, "$it") })
    }

    @Test
    fun `an answer that can't exist does nothing`() {
        for (nonsense in listOf("7", "-1", "banana")) assertEquals(emptyList(), answer(choices, nonsense))
        assertEquals(listOf("no"), answer(confirm, "banana"))
    }

    @Test
    fun `only yes is yes`() {
        assertEquals(listOf("yes"), answer(confirm, "true"))
        assertEquals(listOf("no"), answer(confirm, "false"))
        assertEquals(listOf("no"), answer(confirm, null))
    }

    @Test
    fun `typed text arrives, also with lines above the box`() {
        assertEquals(listOf("typed My Town"), answer(input(), "[\"My Town\"]"))
        assertEquals(listOf("typed My Town"), answer(input(text("Pick a name")), "[null,\"My Town\"]"))
        assertEquals(listOf("typed Way too"), answer(input(), "[\"Way too long\"]"))
        assertEquals(listOf("closed"), answer(input(), null))
    }

    @Test
    fun `buttons don't have our colours, the text does`() {
        val simple = Forms.build(choices) { it() } as SimpleForm
        assertEquals(listOf("First\n§8Hint", "Second"), simple.buttons().map { it?.text() })
        assertEquals("§cOne\n§cTwo", simple.content())
        assertEquals("Yes", (Forms.build(confirm) { it() } as ModalForm).button1())
        assertEquals("Name", (Forms.build(input()) { it() } as CustomForm).title())
    }
}
