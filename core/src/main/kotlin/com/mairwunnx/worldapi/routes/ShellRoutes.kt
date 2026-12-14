package com.mairwunnx.worldapi.routes

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.api.Scope
import com.mairwunnx.worldapi.api.badRequest
import com.mairwunnx.worldapi.api.endpoints
import com.mairwunnx.worldapi.api.notFound
import com.mairwunnx.worldapi.core.Shell
import com.mairwunnx.worldapi.files.ServerFiles.Access
import com.mairwunnx.worldapi.model.ShellCommand
import com.mairwunnx.worldapi.model.ShellInfo
import com.mairwunnx.worldapi.model.ShellResult
import io.ktor.http.HttpStatusCode
import kotlin.io.path.isDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** The shell's path, which a singleplayer world leaves out: its folder is the player's own game. */
const val SHELL_PATH = "/server/shell"

val shellRoutes = endpoints("Server", Scope.SERVER_READ) {
    get<ShellInfo>(
        SHELL_PATH, "Whether shell commands run here, and their limits", scope = Scope.HOST_EXECUTE,
        description = "`enabled` is config.yml shell.enabled: while it's false, POST answers 403 shell_disabled. Singleplayer worlds don't have this endpoint.",
    ) {
        ShellInfo(config.shell.enabled, Shell.name, Shell.DEFAULT_TIMEOUT_SECONDS, Shell.MAX_TIMEOUT_SECONDS, Shell.MAX_RUNNING)
    }

    post<ShellCommand, ShellResult>(
        SHELL_PATH, "Run a shell command in the server folder", Scope.HOST_EXECUTE,
        description = "Runs `command` with /bin/sh -c on Linux and macOS, or cmd.exe /c on Windows (`shell` in the answer says which), as the user the server runs as. " +
            "It starts in the server folder, or in `cwd` inside it, sees the server's environment variables, and reads EOF from stdin, so it can't ask anything. " +
            "Needs host:execute, which only owner has, and config.yml shell.enabled, which is off until someone on the host turns it on: 403 shell_disabled otherwise. " +
            "`timeoutSeconds` (1–${Shell.MAX_TIMEOUT_SECONDS}, ${Shell.DEFAULT_TIMEOUT_SECONDS} by default) ends it and every process it started, with `timedOut` and no `exitCode`. " +
            "`output` holds stdout and stderr together, in order: its first and last ${Shell.HALF / 1_024} KiB, the middle cut with a note and `truncated` when it's longer. " +
            "WorldAPI's tokens in it are blanked, as in the console. ${Shell.MAX_RUNNING} commands run at once at most: another answers 429 shell_busy. " +
            "The audit log keeps the command, its exit code, and how long it ran. Singleplayer worlds don't have this endpoint.",
    ) { request ->
        auditTarget = api.console.clean(request.command)
        if (!config.shell.enabled) {
            throw ApiException(HttpStatusCode.Forbidden, "shell_disabled", "Shell commands are off. Set shell.enabled: true in WorldAPI's config.yml on the host, then run /worldapi reload")
        }
        if (request.command.isBlank()) badRequest("command is empty")
        if (request.timeoutSeconds !in 1..Shell.MAX_TIMEOUT_SECONDS) badRequest("timeoutSeconds must be within 1..${Shell.MAX_TIMEOUT_SECONDS}")
        val folder = request.cwd?.let { api.files.resolve(it, Access.READ) } ?: api.files.root
        if (!folder.isDirectory()) notFound("folder_not_found", "${request.cwd} isn't a folder in the server folder")
        val result = runInterruptible(Dispatchers.IO) { api.shell.run(request.command, folder, request.timeoutSeconds * 1_000L) }
            ?: throw ApiException(HttpStatusCode.TooManyRequests, "shell_busy", "${Shell.MAX_RUNNING} commands run already; try again once one ends")
        val where = request.cwd?.let { " in ${api.files.relative(folder)}" }.orEmpty()
        auditDetail = (if (result.timedOut) "timed out after ${request.timeoutSeconds} s" else "exit ${result.exitCode}") + ", ${result.durationMs} ms" + where
        ShellResult(Shell.name, result.exitCode, result.output, result.durationMs, result.timedOut, result.truncated)
    }
}
