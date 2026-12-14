package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.model.RestartStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * A restart or stop with a countdown in chat: it warns players at set marks, saves everything, and stops
 * the server. Whatever runs the server (Docker's restart policy, a start script loop) brings it
 * back. One restart at a time; scheduling another replaces it. The platform says how: [broadcast] a gold line to
 * everyone, and [shutdown] saves and stops, both on the server thread.
 */
class Restart(
    private val main: MainThread,
    private val scope: CoroutineScope,
    private val broadcast: (String) -> Unit,
    private val shutdown: () -> Unit,
    private val secondMillis: Long = 1_000,
    /** This run's id, which every status carries. */
    private val bootId: String? = null,
    /** Called on the server thread when the countdown ends, before [shutdown]. */
    private val stopping: () -> Unit = {},
) {
    private class Pending(val job: Job, val at: Instant, val message: String?, val stop: Boolean)

    @Volatile
    private var pending: Pending? = null

    /** With [stop], players hear that the server stops rather than restarts; what runs it decides whether it comes back. */
    fun schedule(seconds: Int, message: String?, stop: Boolean = false): RestartStatus = synchronized(this) {
        val verb = if (stop) "stops" else "restarts"
        pending?.job?.cancel()
        val at = Instant.now().plusSeconds(seconds.toLong())
        val job = scope.launch {
            for (left in seconds downTo 1) {
                if (left == seconds || left in MARKS) say("Server $verb in ${duration(left)}" + (message?.let { ": $it" } ?: ""))
                delay(secondMillis)
            }
            // A busy tick only delays the restart; it never calls it off.
            while (true) {
                try {
                    main.call {
                        broadcast(if (stop) "Server stopping now" else "Server restarting now")
                        stopping()
                        shutdown()
                    }
                    break
                } catch (_: ApiException) {
                    delay(secondMillis)
                }
            }
        }
        pending = Pending(job, at, message, stop)
        status()
    }

    /** Stops a pending restart and tells the players; false when there was none. */
    suspend fun cancel(): Boolean {
        val stopped = synchronized(this) { pending?.also { pending = null } } ?: return false
        if (!stopped.job.isActive) return false
        stopped.job.cancel()
        say(if (stopped.stop) "Stop cancelled" else "Restart cancelled")
        return true
    }

    /** Drops a pending restart without a word, as when WorldAPI itself shuts down. */
    fun close() {
        synchronized(this) { pending?.job?.cancel(); pending = null }
    }

    fun status(): RestartStatus {
        val current = pending?.takeIf { it.job.isActive } ?: return RestartStatus(scheduled = false, bootId = bootId)
        val left = (current.at.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) / 1000
        return RestartStatus(scheduled = true, at = current.at.toString(), secondsLeft = left, message = current.message, kind = if (current.stop) "stop" else "restart", bootId = bootId)
    }

    /** A warning lost to a busy tick isn't worth stopping the countdown for. */
    private suspend fun say(text: String) {
        try {
            main.call { broadcast(text) }
        } catch (_: ApiException) {
        }
    }

    companion object {
        private val MARKS = setOf(3600, 1800, 900, 600, 300, 120, 60, 30, 10, 5, 4, 3, 2, 1)

        fun duration(seconds: Int): String = when {
            seconds >= 60 && seconds % 60 == 0 -> (seconds / 60).let { if (it == 1) "1 minute" else "$it minutes" }
            seconds == 1 -> "1 second"
            else -> "$seconds seconds"
        }
    }
}
