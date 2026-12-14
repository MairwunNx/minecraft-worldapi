package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.events.ApiEvent
import com.mairwunnx.worldapi.events.Topic
import com.mairwunnx.worldapi.model.Phase
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.lang.management.ManagementFactory
import java.time.Instant
import java.util.UUID

/**
 * Which run of the server this is and how far along it is. WorldAPI never waits for a restart itself: a client keeps
 * [id], schedules a restart, and watches `GET /server` answer `stopping`, then nothing, then a new [id] that goes
 * from `starting` to `running`. Every server WorldAPI serves gets its own: each run of a dedicated server, each
 * singleplayer world opened.
 */
class Boot {
    val id: String = UUID.randomUUID().toString()

    /** When the Java process started, which is when the server started loading. */
    val startedAt: Instant = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().startTime)

    @Volatile
    var phase: Phase = Phase.STARTING
        private set

    @Volatile
    var readyAt: Instant? = null
        private set

    /** The length of logs/latest.log when the server became ready, so the startup report reads up to there. */
    @Volatile
    var logMark: Long? = null
        private set

    /** The server loaded; true the first time only. [mark] measures the log then. */
    fun ready(mark: () -> Long? = { null }): Boolean = synchronized(this) {
        if (phase != Phase.STARTING) return false
        logMark = runCatching(mark).getOrNull()
        readyAt = Instant.now()
        phase = Phase.RUNNING
        true
    }

    /** The server goes down: a countdown ended, or the stop began. True the first time only. */
    fun stopping(): Boolean = synchronized(this) {
        if (phase == Phase.STOPPING) return false
        phase = Phase.STOPPING
        true
    }

    /** A `server.status` event with [status], this run's id, and its phase. */
    fun event(status: String, more: JsonObjectBuilder.() -> Unit = {}) = ApiEvent(Topic.SERVER_STATUS, buildJsonObject {
        put("status", status)
        put("phase", phase.id)
        put("bootId", id)
        more()
    })
}
