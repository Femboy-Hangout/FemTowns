package dev.femtowns.plugin.bedrock

import dev.femtowns.plugin.menus.Choices
import dev.femtowns.plugin.menus.Confirm
import dev.femtowns.plugin.menus.Screen
import dev.femtowns.plugin.menus.TextInput
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.geysermc.cumulus.form.CustomForm
import org.geysermc.cumulus.form.Form
import org.geysermc.cumulus.form.ModalForm
import org.geysermc.cumulus.form.SimpleForm

/**
 * Makes a form out of a [Screen]. Only touch this when Floodgate or Geyser is enabled: they bring the form classes.
 *
 * closedOrInvalidResultHandler has to be the kind with a parameter. The one without skips answers it can't read.
 */
internal object Forms {
    /** Throws when the form classes aren't there. */
    fun check() {
        SimpleForm.builder()
    }

    fun build(screen: Screen, answer: (() -> Unit) -> Unit): Form = when (screen) {
        is Choices -> SimpleForm.builder()
            .title(plain(screen.title))
            .content(coloured(screen.text))
            .apply { screen.all.forEach { button -> button(plain(button.label) + button.hint?.let { "\n§8${plain(it)}" }.orEmpty()) } }
            .validResultHandler { response -> answer(screen.all[response.clickedButtonId()].action) }
            .build()

        is Confirm -> ModalForm.builder()
            .title(plain(screen.title))
            .content(coloured(screen.text))
            .button1(plain(screen.yes))
            .button2(plain(screen.no))
            .validResultHandler { response -> answer(if (response.clickedFirst()) screen.onYes else screen.onNo) }
            .closedOrInvalidResultHandler { _ -> answer(screen.onNo) }
            .build()

        is TextInput -> CustomForm.builder()
            .title(plain(screen.title))
            .apply { if (screen.text.isNotEmpty()) label(coloured(screen.text)) }
            .input(plain(screen.label), "", screen.start.take(screen.maxLength))
            // Asked by type, so the label above it can't be mistaken for the answer.
            .validResultHandler { response -> response.asInput().let { typed -> answer { screen.onText(screen.clean(typed)) } } }
            .closedOrInvalidResultHandler { _ -> answer(screen.onClose) }
            .build()
    }

    /** Titles and buttons don't have our colours: Bedrock's buttons are light, so they can't be read on them. Only the hint is dark gray. */
    private fun plain(text: Component): String = PlainTextComponentSerializer.plainText().serialize(text)

    /** Bedrock only knows the 16 old colours. This picks the closest one. */
    private fun coloured(lines: List<Component>): String =
        lines.joinToString("\n") { LegacyComponentSerializer.legacySection().serialize(it) }
}
