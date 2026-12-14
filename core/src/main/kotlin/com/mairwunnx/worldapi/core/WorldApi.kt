package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.admin.AdminAccounts
import com.mairwunnx.worldapi.admin.Icons
import com.mairwunnx.worldapi.api.ApiJson
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.events.ApiEvent
import com.mairwunnx.worldapi.events.EventBus
import com.mairwunnx.worldapi.events.Topic
import com.mairwunnx.worldapi.events.Vanished
import com.mairwunnx.worldapi.extensions.Extensions
import com.mairwunnx.worldapi.files.ConfigValues
import com.mairwunnx.worldapi.files.Fetcher
import com.mairwunnx.worldapi.files.ServerFiles
import com.mairwunnx.worldapi.model.ApplyChange
import com.mairwunnx.worldapi.model.LogLine
import com.mairwunnx.worldapi.model.StartupReport
import com.mairwunnx.worldapi.script.Scripts
import com.mairwunnx.worldapi.stats.Experience
import com.mairwunnx.worldapi.stats.StatsSource
import com.mairwunnx.worldapi.stats.Tamed
import com.mairwunnx.worldapi.store.History
import com.mairwunnx.worldapi.tokens.TokenStore
import com.mairwunnx.worldapi.webhooks.Addresses
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.JsonObject
import kotlin.math.round

/**
 * The services every handler and listener shares, on any platform; each platform's subclass adds its game. The config
 * swaps atomically on reload.
 */
abstract class WorldApi(
    val main: MainThread,
    val history: History,
    val bus: EventBus,
    val tokens: TokenStore,
    private val configRef: AtomicReference<WorldApiConfig>,
    val version: String,
    /** Vanished players, for code off the server thread. */
    val vanished: Vanished,
    /** Other plugins' or mods' namespaces, from the expansion API. */
    val extensions: Extensions,
    /** Animals each player has tamed, which WorldAPI counts itself. */
    val tamed: Tamed,
    /** Experience each player gained, which WorldAPI counts itself. */
    val experience: Experience,
    /** Admin panel accounts and sessions. */
    val accounts: AdminAccounts,
    /** Item icons for the panel, from the game's own textures. */
    val icons: Icons?,
    /** The server folder, for /files. */
    val files: ServerFiles,
    /** Webhooks from config.yml and the ones admins made. */
    val webhooks: com.mairwunnx.worldapi.webhooks.Webhooks,
) {
    val config: WorldApiConfig get() = configRef.get()

    /** This run of the server: its id and phase, for clients that wait out a restart. */
    val boot = Boot()

    /** The log the server writes from its start, which GET /server/startup reads. */
    open val latestLog: Path get() = files.root.resolve("logs").resolve("latest.log")

    /** Where WorldAPI keeps its own data: its database, tokens, and the last startup report. */
    abstract val dataFolder: Path

    /** The last run's startup report, read before this run's replaces it. */
    val startups by lazy { Startups(dataFolder.resolve(Startups.FILE)) }

    /**
     * The server loaded: `running` from now on, with the log's length kept for the startup report, which is saved for
     * the next run off the calling thread.
     */
    fun ready(): Boolean {
        if (!boot.ready { Files.size(latestLog) }) return false
        Thread.ofVirtual().name("WorldAPI startup report").start {
            runCatching { startups.save(startupReport()) }
        }
        return true
    }

    /** How this run loaded, every line included; GET /server/startup trims it for the caller. Reads a file: not on the server thread. */
    fun startupReport(): StartupReport {
        val report = StartupLog.read(latestLog, boot.logMark, integrated, console::clean)
        val ready = boot.readyAt
        return StartupReport(
            bootId = boot.id,
            phase = boot.phase,
            startedAt = boot.startedAt.toString(),
            readyAt = ready?.toString(),
            loadSeconds = ready?.let { round(Duration.between(boot.startedAt, it).toMillis() / 10.0) / 100 },
            notEnabled = runCatching { notEnabled() }.getOrDefault(emptyList()),
            errors = report.sources.sumOf { it.errors },
            warnings = report.sources.sumOf { it.warnings },
            sources = report.sources,
            logRead = report.read,
        )
    }

    /** The server goes down: `stopping` from now on, and `server.status` says so once. */
    fun stopping() {
        if (boot.stopping()) bus.publish(boot.event("stopping"))
    }

    /** Whether this is the server under a singleplayer world. */
    open val integrated: Boolean get() = false

    /** Plugins that are installed but not enabled; any thread, since the server thread may still be loading. */
    open fun notEnabled(): List<String> = emptyList()

    /** Downloads for POST /files/fetch, by config.yml's files.fetch; tests swap it for one that reaches a local server. */
    var fetcher = Fetcher({ url -> config.files.fetch.let { Addresses.refusal(url, it.httpsOnly, it.privateAddresses) } })

    /** Recent console lines, filled by the platform's log appender. */
    val console = ConsoleLog({ config.limits.consoleLines }, { config.auth.tokens.map { it.token } }).also { log ->
        log.listener = { line ->
            if (bus.interest(Topic.SERVER_CONSOLE)) {
                bus.stream(ApiEvent(Topic.SERVER_CONSOLE, ApiJson.encodeToJsonElement(LogLine.serializer(), line) as JsonObject))
            }
        }
    }

    /** Shell commands for POST /server/shell, their output cleaned like the console's. */
    val shell = Shell(console::clean)

    /** Everyone's statistics, for leaderboards and aggregates. */
    abstract val statistics: StatsSource

    /** Java scripts, or null on a platform that doesn't run them. */
    abstract val scripts: Scripts?

    /** A player's name from the server's records, or null when it never saw them. */
    abstract suspend fun playerName(uuid: UUID): String?

    /** Who is online now, each with whether a vanish plugin or mod hides them right now. */
    abstract suspend fun online(): List<Pair<UUID, Boolean>>

    /** The server's own configs, relative to its folder, in the order a person would look for them. */
    abstract val serverConfigs: List<String>

    /** What a saved file may need before it counts, for files [applyFor] has no rule for. */
    abstract val configNote: String

    /**
     * How a write to [file] ([relative] to the server folder) takes effect, or null when no rule knows the file.
     * Every platform starts from [com.mairwunnx.worldapi.files.Apply.shared] and adds its own rules.
     */
    open suspend fun applyFor(file: Path, relative: String): ApplyChange? =
        com.mairwunnx.worldapi.files.Apply.shared(relative, files.root, listFiles)

    /** The folders of the worlds the server has loaded, which /files never deletes or moves. */
    abstract suspend fun worldFolders(): List<Path>

    /** Lists the server keeps in memory and saves over any edit, so writes go through it ([applyList]). */
    open val listFiles: Set<String> = setOf("ops.json", "whitelist.json", "banned-players.json", "banned-ips.json")

    /** How `/files/set` changes YAML on this platform. */
    abstract val yaml: ConfigValues.Yaml

    /** Where each plugin's or mod's configs live, by its name: folders to look through, or single files. */
    abstract suspend fun configFolders(): Map<String, List<Path>>

    /** Applies [text] as the new content of one of [listFiles] through the server; answers what changed, for the audit log. */
    abstract suspend fun applyList(file: String, text: String): String

    /** What the API changed in worlds, to undo; each platform keeps its own copy of a block. */
    abstract val changes: com.mairwunnx.worldapi.changes.Changes<*>

    /** Every key in one of [com.mairwunnx.worldapi.routes.REGISTRIES], such as `minecraft:stone` in `block`. Any thread. */
    abstract fun registryKeys(registry: String): List<String>

    /** The overworld's day, counted from 1, and when the first player first joined, from the server's own records. */
    abstract suspend fun calendar(): Pair<Long, Long?>
}
