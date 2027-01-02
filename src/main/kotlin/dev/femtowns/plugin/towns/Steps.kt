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

/** It's paid and not refunded, because we couldn't save that it's off. What's saved still says they're paying, so the next start finishes it. */
internal class StillPaid(cause: Throwable) : RuntimeException("It's still paid", cause)

internal val Throwable.isStillPaid get() = generateSequence(this) { it.cause }.any { it is StillPaid }

/**
 * After [error] went wrong with something that's paid. [callOff] saves that it's off, and only then [refund] gives the money back: the other
 * way round the next start could still finish it, and they'd have both. Always fails: with [error] when it's refunded, else with
 * [StillPaid]. When the server is stopping ([running] is false) the next start finishes it.
 */
internal fun <T> refundAfter(error: Throwable, running: Boolean, callOff: () -> CompletableFuture<*>, refund: () -> Unit): CompletableFuture<T> {
    if (!running) return CompletableFuture.failedFuture(StillPaid(error))
    return callOff().handle { _, unsaved ->
        if (unsaved != null) throw StillPaid(unsaved)
        refund()
        throw error
    }
}

/** Only for the live tests, which kill the server while it waits here. */
private val pauseAt: String? = System.getProperty("femtowns.pause-at")

internal fun pauseForTest(step: String) {
    if (pauseAt != step) return
    java.util.logging.Logger.getLogger("FemTowns").warning("Waiting at '$step' for the test")
    Thread.sleep(30_000)
}

private val failAt: List<String> = System.getProperty("femtowns.fail-at").orEmpty().split(',')

/** For when saving goes wrong after something was paid. On the database's thread, and it waits a moment, so the test can do something in between. */
internal fun failForTest(step: String) {
    if (step !in failAt) return
    java.util.logging.Logger.getLogger("FemTowns").warning("Failing at '$step' for the test")
    Thread.sleep(6000)
    error("The test made '$step' fail")
}
