package dev.femtowns.plugin.bedrock

import org.geysermc.cumulus.form.Form
import org.geysermc.floodgate.api.FloodgateApi
import org.geysermc.geyser.api.GeyserApi
import java.util.UUID

/** Only touch this when Floodgate is enabled. */
internal object FloodgateBridge {
    fun isBedrock(player: UUID): Boolean = FloodgateApi.getInstance().isFloodgatePlayer(player)
    fun send(player: UUID, form: Form): Boolean = FloodgateApi.getInstance().sendForm(player, form)
}

/** Only touch this when Geyser is enabled. */
internal object GeyserBridge {
    fun isBedrock(player: UUID): Boolean = GeyserApi.api().isBedrockPlayer(player)
    fun send(player: UUID, form: Form): Boolean = GeyserApi.api().sendForm(player, form)
}
