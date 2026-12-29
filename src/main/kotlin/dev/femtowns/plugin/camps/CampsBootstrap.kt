package dev.femtowns.plugin.camps

import io.papermc.paper.plugin.bootstrap.BootstrapContext
import io.papermc.paper.plugin.bootstrap.PluginBootstrap
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents

/** Adds the data pack that puts camps in new land. The server only reads those while starting, never on a plugin reload. */
class CampsBootstrap : PluginBootstrap {
    override fun bootstrap(context: BootstrapContext) {
        context.lifecycleManager.registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY) { event ->
            val pack = checkNotNull(javaClass.getResource("/femtowns_datapack")) { "The camps are missing from the jar" }
            event.registrar().discoverPack(pack.toURI(), "camps")
        }
    }
}
