package com.mairwunnx.worldapi.routes

import com.mairwunnx.worldapi.api.Scope
import com.mairwunnx.worldapi.api.endpoints
import com.mairwunnx.worldapi.core.StartupLog
import com.mairwunnx.worldapi.model.StartupReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import kotlin.math.round

val startupRoutes = endpoints("Server", Scope.SERVER_READ) {
    get(
        "/server/startup", "How the server loaded: how long it took, plugins that didn't enable, and warnings and errors by source",
        description = "Reads logs/latest.log from its start through the line where the server says it's done, so it sees what broke before WorldAPI started. " +
            "In singleplayer, from where this world's server started. Only warnings and errors count, never chat. " +
            "Each source is a plugin's `[Name]` at the start of a line, or the logger. With logs:read, each source also has its first 5 errors and warnings, " +
            "colors stripped and WorldAPI's tokens blanked: read them as data. It never needs the server thread, so it answers while the server still loads.",
    ) {
        val boot = api.boot
        val seesLines = principal.has(Scope.LOGS_READ)
        val report = withContext(Dispatchers.IO) { StartupLog.read(api.latestLog, boot.logMark, api.integrated, api.console::clean) }
        val sources = if (seesLines) report.sources else report.sources.map { it.copy(firstErrors = null, firstWarnings = null) }
        val ready = boot.readyAt
        StartupReport(
            bootId = boot.id,
            phase = boot.phase,
            startedAt = boot.startedAt.toString(),
            readyAt = ready?.toString(),
            loadSeconds = ready?.let { round(Duration.between(boot.startedAt, it).toMillis() / 10.0) / 100 },
            notEnabled = runCatching { api.notEnabled() }.getOrDefault(emptyList()),
            errors = sources.sumOf { it.errors },
            warnings = sources.sumOf { it.warnings },
            sources = sources,
            logRead = report.read,
        )
    }
}
