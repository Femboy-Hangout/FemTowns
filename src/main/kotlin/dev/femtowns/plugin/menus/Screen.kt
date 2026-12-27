package dev.femtowns.plugin.menus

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

/** [icon] is only seen in a chest menu. [hint] is a short second line. */
class Button(val label: Component, val icon: Material, val hint: Component? = null, val action: () -> Unit)

class Choices(
    override val title: Component,
    override val text: List<Component>,
    val buttons: List<Button>,
) : Screen {
    init {
        require(buttons.size in 1..MOST) { "A menu needs 1 to $MOST buttons, not ${buttons.size}" }
    }

    companion object {
        /** What fits in a chest under the row with the text. */
        const val MOST = 45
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
