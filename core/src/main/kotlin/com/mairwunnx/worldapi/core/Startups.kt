package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.model.StartupReport
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * The last run's startup report, so a client compares how the server loaded before and after a restart. One file in
 * WorldAPI's data folder holds it, where /files never reaches: each run reads it once, then writes its own over it
 * when the server is ready. No history: the logs under `logs/` keep that.
 */
class Startups(private val file: Path) {
    /** The report of the run before this one; null on the first run, or when the file is unreadable. */
    val previous: StartupReport? = runCatching {
        if (Files.isRegularFile(file)) JSON.decodeFromString(StartupReport.serializer(), Files.readString(file)) else null
    }.getOrNull()

    /** Keeps [report] for the next run, without its own previous one. */
    fun save(report: StartupReport) {
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.writeString(temporary, JSON.encodeToString(StartupReport.serializer(), report.copy(previous = null)))
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val FILE = "startup.json"

        private val JSON = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
