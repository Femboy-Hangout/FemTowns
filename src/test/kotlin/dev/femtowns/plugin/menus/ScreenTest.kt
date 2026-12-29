package dev.femtowns.plugin.menus

import net.kyori.adventure.text.Component
import org.bukkit.Material
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScreenTest {
    private val button = Button(Component.text("a"), Material.STONE) {}

    @Test
    fun `everything has its own slot, and buttons stay inside the border`() {
        for (count in 0..Choices.MOST) {
            val menu = Choices(Component.empty(), emptyList(), List(count) { Button(Component.empty(), Material.STONE) {} },
                tools = List(Choices.MOST_TOOLS) { Button(Component.empty(), Material.STONE) {} }, pages = Pages(1, 3) {}, onBack = {})
            val slots = ChestMenu.slots(menu)
            val size = ChestMenu.size(menu)
            assertEquals(menu.all.toSet(), slots.values.toSet(), "$count buttons")
            assertTrue(size <= 54 && slots.keys.all { it in 9 until size })
            assertTrue(size - 5 !in slots, "The page number goes there")
            assertTrue(slots.filterValues { it in menu.buttons }.keys.all { it % 9 in 1..7 && it < size - 9 })
        }
    }

    @Test
    fun `the first page has no previous and the last no next`() {
        fun page(page: Int, count: Int) = Choices(Component.empty(), emptyList(), listOf(button), pages = Pages(page, count) {})
        assertEquals(listOf(null, null), page(0, 1).let { listOf(it.previous, it.next) })
        assertEquals(listOf(true, false), page(0, 2).let { listOf(it.previous == null, it.next == null) })
        assertEquals(listOf(false, true), page(1, 2).let { listOf(it.previous == null, it.next == null) })
    }

    @Test
    fun `a menu that can't fit is refused`() {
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
