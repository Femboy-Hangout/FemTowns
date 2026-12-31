package dev.femtowns.plugin.menus

import dev.femtowns.plugin.Messages
import net.kyori.adventure.text.Component
import org.bukkit.Material

/**
 * One menu, described once. [Menus] shows it as a chest menu or window on Java and as a form on Bedrock, so neither can
 * be forgotten.
 *
 * What a button does runs on the player's own thread, at most once, and only while they're online. A screen can stay
 * open for a long time, so check everything (money, is it still for sale) again in there.
 */
sealed interface Screen {
    val title: Component
    /** The lines above the buttons. */
    val text: List<Component>
}

/**
 * [icon] and [lore] are only seen in a chest menu. [hint] is the short second line on a form's button, and the lore too
 * when there's no longer one.
 */
class Button(
    val label: Component,
    val icon: Material,
    val hint: Component? = null,
    val lore: List<Component> = listOfNotNull(hint),
    val action: () -> Unit,
)

/** Which page this is, counted from 0. */
class Pages(val page: Int, val count: Int, val open: (Int) -> Unit)

/** Something to read, as its own item in a chest. */
class Fact(val icon: Material, val text: Component)

/**
 * [tools] are about the menu itself, like "Find a new one", and sit in the bottom row. [facts] are for a page without
 * buttons: a chest hides [text] behind one icon, so it looks empty without them. A form shows [text] and skips these.
 */
class Choices(
    override val title: Component,
    override val text: List<Component>,
    val buttons: List<Button>,
    val icon: Material = Material.BOOK,
    val tools: List<Button> = emptyList(),
    val pages: Pages? = null,
    val facts: List<Fact> = emptyList(),
    onBack: (() -> Unit)? = null,
) : Screen {
    val previous = pages?.takeIf { it.page > 0 }?.let { Button(Messages.text("menu.previous"), Material.SPECTRAL_ARROW) { it.open(it.page - 1) } }
    val next = pages?.takeIf { it.page < it.count - 1 }?.let { Button(Messages.text("menu.next"), Material.SPECTRAL_ARROW) { it.open(it.page + 1) } }
    val back = onBack?.let { Button(Messages.text("menu.back"), Material.ARROW, action = it) }

    /** Everything that can be pressed, in the order a form shows it. */
    val all: List<Button> = buttons + listOfNotNull(next, previous) + tools + listOfNotNull(back)

    init {
        require(buttons.size <= MOST) { "A menu fits $MOST buttons, not ${buttons.size}" }
        require(tools.size <= MOST_TOOLS) { "A menu fits $MOST_TOOLS tools, not ${tools.size}" }
        require(facts.isEmpty() || buttons.isEmpty() && facts.size <= MOST_FACTS) { "Facts need one row for themselves" }
        require(all.isNotEmpty()) { "A menu needs something to press" }
    }

    companion object {
        /** Four rows of seven, inside the border of a chest. */
        const val MOST = 28
        const val MOST_TOOLS = 3
        const val MOST_FACTS = 7
    }
}

/** A yes or no question. Closing it counts as no. */
class Confirm(
    override val title: Component,
    override val text: List<Component>,
    val yes: Component,
    val no: Component,
    val onNo: () -> Unit = {},
    val onYes: () -> Unit,
) : Screen

/** One line to type. [onClose] runs when it's closed without sending. */
class TextInput(
    override val title: Component,
    override val text: List<Component>,
    val label: Component,
    val start: String = "",
    val maxLength: Int = 32,
    val onClose: () -> Unit = {},
    val onText: (String) -> Unit,
) : Screen {
    /** Bedrock's text box has no limit of its own. */
    fun clean(typed: String?): String = typed.orEmpty().filterNot(Char::isISOControl).trim().take(maxLength).trim()
}
