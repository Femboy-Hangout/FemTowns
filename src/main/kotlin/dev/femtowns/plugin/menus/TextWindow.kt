@file:Suppress("UnstableApiUsage")

package dev.femtowns.plugin.menus

import dev.femtowns.plugin.Messages
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import org.bukkit.entity.Player
import java.time.Duration

/** A [TextInput] as Minecraft's own dialog window. No anvil or sign, so there's never an item or block to lose. */
internal object TextWindow {
    const val FIELD = "text"
    private val options = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build()

    fun show(player: Player, screen: TextInput, answer: (() -> Unit) -> Unit) {
        val done = button(Messages.text("menu.done")) { typed -> answer { screen.onText(screen.clean(typed)) } }
        // Escape presses this one too.
        val cancel = button(Messages.text("menu.cancel")) { answer(screen.onClose) }
        val base = DialogBase.builder(screen.title)
            .body(screen.text.map { DialogBody.plainMessage(it) })
            .inputs(listOf(DialogInput.text(FIELD, screen.label).initial(screen.start.take(screen.maxLength)).maxLength(screen.maxLength).build()))
            .build()
        player.showDialog(Dialog.create { it.empty().base(base).type(DialogType.confirmation(done, cancel)) })
    }

    private fun button(label: Component, pressed: (String?) -> Unit): ActionButton =
        ActionButton.builder(label)
            .action(DialogAction.customClick(DialogActionCallback { view, _ -> pressed(view.getText(FIELD)) }, options))
            .build()
}
