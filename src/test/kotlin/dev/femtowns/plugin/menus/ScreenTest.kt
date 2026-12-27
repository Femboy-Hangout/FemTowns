package dev.femtowns.plugin.menus

import net.kyori.adventure.text.Component
import org.bukkit.Material
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScreenTest {
    @Test
    fun `every button gets its own slot, never the one with the text`() {
        for (count in 1..Choices.MOST) {
            val slots = ChestMenu.buttonSlots(count)
            assertEquals(count, slots.toSet().size)
            assertTrue(slots.all { it in 9..53 }, "$count buttons: $slots")
        }
    }

    @Test
    fun `a menu that can't fit is refused`() {
        val button = Button(Component.text("a"), Material.STONE) {}
        assertFailsWith<IllegalArgumentException> { Choices(Component.empty(), emptyList(), List(Choices.MOST + 1) { button }) }
        assertFailsWith<IllegalArgumentException> { Choices(Component.empty(), emptyList(), emptyList()) }
    }

    @Test
    fun `typed text is cut and cleaned`() {
        val input = TextInput(Component.empty(), emptyList(), Component.empty(), maxLength = 8) {}
        assertEquals("My Town", input.clean("  My\n Town  "))
        assertEquals("12345678", input.clean("1234567890"))
        assertEquals("", input.clean(null))
    }
}
