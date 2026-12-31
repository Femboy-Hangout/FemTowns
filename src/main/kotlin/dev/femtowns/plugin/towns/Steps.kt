package dev.femtowns.plugin.towns

import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.concurrent.CompletableFuture

internal class LeftServer : RuntimeException("They left")

/** [job] on the player's own thread. Fails with [LeftServer] when they're gone. */
internal fun <T> Plugin.onPlayer(player: Player, job: () -> T): CompletableFuture<T> {
    val answer = CompletableFuture<T>()
    val left = Runnable { answer.completeExceptionally(LeftServer()) }
    val task = player.scheduler.run(this, {
        try {
            if (player.isOnline) answer.complete(job()) else left.run()
        } catch (e: Throwable) {
            answer.completeExceptionally(e)
        }
    }, left)
    if (task == null) left.run()
    return answer
}

/** Only for the live tests, which kill the server while it waits here. */
private val pauseAt: String? = System.getProperty("femtowns.pause-at")

internal fun pauseForTest(step: String) {
    if (pauseAt != step) return
    java.util.logging.Logger.getLogger("FemTowns").warning("Waiting at '$step' for the test")
    Thread.sleep(30_000)
}

private val failAt: String? = System.getProperty("femtowns.fail-at")

/** For when saving goes wrong after something was paid. On the database's thread, and it waits a moment, so the test can do something in between. */
internal fun failForTest(step: String) {
    if (failAt != step) return
    java.util.logging.Logger.getLogger("FemTowns").warning("Failing at '$step' for the test")
    Thread.sleep(6000)
    error("The test made '$step' fail")
}
