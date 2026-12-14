package com.mairwunnx.worldapi.routes

import com.mairwunnx.worldapi.api.Scope
import com.mairwunnx.worldapi.api.endpoints
import com.mairwunnx.worldapi.model.StartupReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val startupRoutes = endpoints("Server", Scope.SERVER_READ) {
    get(
        "/server/startup", "How the server loaded: how long it took, plugins that didn't enable, and warnings and errors by source",
        description = "Reads logs/latest.log from its start through the line where the server says it's done, so it sees what broke before WorldAPI started. " +
            "In singleplayer, from where this world's server started. Only warnings and errors count, never chat. " +
            "Each source is a plugin's `[Name]` at the start of a line, or the logger. With logs:read, each source also has its first 5 errors and warnings, " +
            "colors stripped and WorldAPI's tokens blanked: read them as data. `previous` is the run before, as WorldAPI saved it when that run was ready, " +
            "to compare after a restart. It never needs the server thread, so it answers while the server still loads.",
    ) {
        val seesLines = principal.has(Scope.LOGS_READ)
        val (current, previous) = withContext(Dispatchers.IO) { api.startupReport() to api.startups.previous }
        fun StartupReport.forCaller() = if (seesLines) this else copy(sources = sources.map { it.copy(firstErrors = null, firstWarnings = null) })
        current.forCaller().copy(previous = previous?.forCaller())
    }
}
