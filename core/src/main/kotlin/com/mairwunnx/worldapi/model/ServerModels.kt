package com.mairwunnx.worldapi.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ServerInfo(
    val name: String,
    /** Server software, such as Paper. */
    val brand: String,
    val minecraftVersion: String,
    val build: Int? = null,
    val buildTime: String? = null,
    val apiVersion: String,
    val worldApiVersion: String,
    val motd: String,
    val maxPlayers: Int,
    val onlinePlayers: Int,
    val startedAt: String,
    /** New each time the server starts: a client that saw another one before knows the server restarted since. */
    val bootId: String,
    /** `starting` while the server loads, `running` once it has, `stopping` once a restart's countdown ends or the stop begins. Outside `running`, lists are empty and counts 0. */
    val phase: Phase,
    /** When the server finished loading; absent while it starts. */
    val readyAt: String? = null,
    val uptimeSeconds: Long,
    val defaultGameMode: String,
    val difficulty: String,
    val hardcore: Boolean,
    val onlineMode: Boolean,
    val whitelist: Boolean,
    val viewDistance: Int,
    val simulationDistance: Int,
    val worlds: List<String>,
    val currentTick: Int,
    val tickRate: Float,
    val frozen: Boolean,
    /** Ticks per second over the last minute, at most 20. `/server/performance` has more detail. */
    val tps: Double,
    val tps5m: Double,
    val tps15m: Double,
    /** Milliseconds per tick over the last 100 ticks. */
    val mspt: Double,
    /** Java heap in use, in MiB. */
    val memoryUsedMb: Long,
    val memoryMaxMb: Long,
    /** Across every world. */
    val loadedChunks: Int,
    val entities: Int,
    val datapacks: List<DatapackView> = emptyList(),
    /** What WorldAPI runs on: `paper`, `fabric`, or `neoforge`. */
    val platform: String = "paper",
    /** `dedicated` for a server, `integrated` for the one under a singleplayer world, opened to LAN or not. */
    val side: String = "dedicated",
    /** Whether a singleplayer world is open to LAN; always false on a dedicated server. */
    val lan: Boolean = false,
    /** Whether commands are allowed: always on a server; in singleplayer, the world's “Allow cheats”. */
    val cheats: Boolean = true,
    /** Whether a singleplayer game is paused, so nothing ticks; always false on a dedicated server. */
    val paused: Boolean = false,
)

/** How far along this run of the server is. */
@Serializable
enum class Phase {
    @SerialName("starting") STARTING,
    @SerialName("running") RUNNING,
    @SerialName("stopping") STOPPING;

    val id get() = name.lowercase()
}

@Serializable
data class Performance(
    val tps: Tps,
    /** Milliseconds per tick over the last 100 ticks. */
    val mspt: Mspt,
    val memory: Memory,
    val cpu: Cpu,
    val worlds: List<WorldLoad>,
    val at: String,
    /** GET /server/performance only; the streamed topic leaves it out. */
    val jvm: Jvm? = null,
)

@Serializable
data class Tps(val oneMinute: Double, val fiveMinutes: Double, val fifteenMinutes: Double)

@Serializable
data class Mspt(val average: Double, val p50: Double, val p95: Double, val p99: Double, val max: Double)

@Serializable
data class Memory(val usedBytes: Long, val committedBytes: Long, val maxBytes: Long)

@Serializable
data class Cpu(
    /** Share of all cores this process uses, 0 to 1; null when the JVM can't tell. */
    val process: Double? = null,
    val system: Double? = null,
    val cores: Int,
)

@Serializable
data class WorldLoad(
    val world: String,
    val loadedChunks: Int,
    val entities: Int,
    val tileEntities: Int,
    val players: Int,
    /** The most common entity types and how many are loaded, most first. Only `GET /server/performance` sends it, not the stream. */
    val entityTypes: Map<String, Int>? = null,
)

@Serializable
data class RestartRequest(
    /** Seconds of warning in chat before the server stops, 0–3600. */
    val countdownSeconds: Int = 60,
    /** Said with each warning, such as why the server restarts. */
    val message: String? = null,
)

@Serializable
data class RestartStatus(
    val scheduled: Boolean,
    val at: String? = null,
    val secondsLeft: Long? = null,
    val message: String? = null,
    /** On DELETE: whether a pending restart or stop was called off. */
    val cancelled: Boolean? = null,
    /** `restart` or `stop`; one shutdown is pending at a time, and scheduling either replaces it. */
    val kind: String? = null,
    /** This run's id, as `GET /server` has it: once the server answers with another one, it restarted. */
    val bootId: String? = null,
)

/** How this run of the server loaded, from GET /server/startup. */
@Serializable
data class StartupReport(
    val bootId: String,
    val phase: Phase,
    /** When the Java process started. */
    val startedAt: String,
    /** When the server finished loading; absent while it starts. */
    val readyAt: String? = null,
    /** From startedAt to readyAt; absent while the server starts. */
    val loadSeconds: Double? = null,
    /** Plugins that are installed but didn't enable. Mods always load, or the server doesn't start, so it's empty on Fabric and NeoForge. */
    val notEnabled: List<String>,
    /** Warnings and errors logged while the server loaded, across sources. */
    val errors: Int,
    val warnings: Int,
    /** Who logged them, most errors first. */
    val sources: List<StartupSource>,
    /** False when logs/latest.log couldn't be read, so sources is empty. */
    val logRead: Boolean,
    /** The run before this one, as it loaded, to compare after a restart; absent on the first run. It never has a previous one itself. */
    val previous: StartupReport? = null,
)

@Serializable
data class StartupSource(
    /** A plugin's `[Name]` at the start of the line, or the logger, such as `Minecraft`. */
    val source: String,
    val errors: Int,
    val warnings: Int,
    /** The first 5 of each, with logs:read only. Colors stripped, tokens blanked. */
    val firstErrors: List<StartupLine>? = null,
    val firstWarnings: List<StartupLine>? = null,
)

@Serializable
data class StartupLine(
    /** The time as the log wrote it, such as `19:41:25`. */
    val at: String,
    val message: String,
)

@Serializable
data class ServerLog(
    val lines: List<LogLine>,
    /** Lines held in memory; limits.consoleLines at most. */
    val buffered: Int,
)

@Serializable
data class LogLine(
    val at: String,
    /** `trace`, `debug`, `info`, `warn`, `error`, or `fatal`. */
    val level: String,
    /** Who logged it, such as `Minecraft` or a plugin's name. */
    val logger: String? = null,
    /** Colors stripped; tokens replaced by `[token]` or `[redacted]`. Players write parts of it: chat, names, commands. */
    val message: String,
)

@Serializable
data class PluginInfo(
    val name: String,
    val version: String,
    val enabled: Boolean,
    val description: String? = null,
    val authors: List<String> = emptyList(),
    val website: String? = null,
    /** The plugin's folder, relative to the server folder, as /files takes it. */
    val folder: String? = null,
    /** Its config files (yml, json, properties, toml, conf), relative to the server folder; at most 50. */
    val configs: List<String> = emptyList(),
)

@Serializable
enum class MessageKind {
    @SerialName("chat") CHAT,
    @SerialName("title") TITLE,
    @SerialName("actionbar") ACTIONBAR,
}

@Serializable
data class BroadcastRequest(
    val message: String,
    val kind: MessageKind = MessageKind.CHAT,
    val format: TextFormat = TextFormat.PLAIN,
    /** Only for titles. */
    val subtitle: String? = null,
    val fadeInMillis: Long? = null,
    val stayMillis: Long? = null,
    val fadeOutMillis: Long? = null,
)

@Serializable
data class Delivered(val recipients: Int)

@Serializable
data class CommandRequest(
    /** A console command without the leading slash, such as `time set day`. */
    val command: String,
)

@Serializable
data class CommandResult(val success: Boolean, val output: List<String>)

@Serializable
data class SaveRequest(
    /** Also write player data to disk. */
    val players: Boolean = true,
)

@Serializable
data class SaveResult(val worlds: List<String>, val players: Boolean)

@Serializable
data class Whitelist(val enabled: Boolean, val enforced: Boolean, val players: List<PlayerRef>)

@Serializable
data class WhitelistPatch(
    val enabled: Boolean? = null,
    val enforced: Boolean? = null,
    /** Names or UUIDs to add. Names that never joined are looked up with Mojang. */
    val add: List<String> = emptyList(),
    val remove: List<String> = emptyList(),
)

@Serializable
data class Operators(val players: List<PlayerRef>)

@Serializable
data class OperatorsPatch(val add: List<String> = emptyList(), val remove: List<String> = emptyList())

@Serializable
data class Bans(val players: List<BanView>, val ips: List<BanView>)

@Serializable
data class BanView(
    /** A player name or an IP address. */
    val target: String,
    val uuid: String? = null,
    val reason: String? = null,
    val source: String? = null,
    val created: String? = null,
    /** Absent for a permanent ban. */
    val expires: String? = null,
)

@Serializable
data class BansPatch(
    val ban: List<BanRequest> = emptyList(),
    /** Player names or UUIDs to pardon. */
    val pardon: List<String> = emptyList(),
    val banIps: List<IpBanRequest> = emptyList(),
    val pardonIps: List<String> = emptyList(),
)

@Serializable
data class BanRequest(
    val player: String,
    val reason: String? = null,
    /** Leave out for a permanent ban. */
    val durationSeconds: Long? = null,
)

@Serializable
data class IpBanRequest(val ip: String, val reason: String? = null, val durationSeconds: Long? = null)

/** The JVM inside: memory regions, garbage collection, threads, classes, and buffers. */
@Serializable
data class Jvm(
    val heap: MemoryRegion,
    val nonHeap: MemoryRegion,
    /** Eden, survivor, old generation, metaspace, code cache, as the collector names them. */
    val pools: List<MemoryPool>,
    val gc: List<Collector>,
    val threads: Threads,
    val classesLoaded: Int,
    /** Direct and mapped buffers live outside the heap; Netty and chunk IO use them. */
    val buffers: List<BufferPool>,
)

@Serializable
data class MemoryRegion(val usedBytes: Long, val committedBytes: Long, val maxBytes: Long? = null)

@Serializable
data class MemoryPool(val name: String, val type: String, val usedBytes: Long, val committedBytes: Long, val maxBytes: Long? = null)

@Serializable
data class Collector(val name: String, val count: Long, val timeMillis: Long)

@Serializable
data class Threads(val live: Int, val daemon: Int, val peak: Int)

@Serializable
data class BufferPool(val name: String, val count: Long, val usedBytes: Long, val capacityBytes: Long)

/** The machine and process around the server. */
@Serializable
data class SystemView(
    val os: String,
    val osVersion: String,
    val arch: String,
    val cpus: Int,
    /** 1, 5, and 15 minutes; the last two only where the OS reports them (Linux). */
    val loadAverage: List<Double>? = null,
    val processCpu: Double? = null,
    val systemCpu: Double? = null,
    val memory: HostMemory,
    /** The disk that holds the server folder. */
    val disk: Disk,
    /** cgroup limits when the server runs in a container; absent outside one. */
    val container: ContainerLimits? = null,
    val openFiles: Long? = null,
    val maxOpenFiles: Long? = null,
    /** The server process's resident memory (Linux). */
    val processResidentBytes: Long? = null,
    val java: JavaRuntime,
    val at: String,
)

@Serializable
data class HostMemory(
    val totalBytes: Long? = null,
    val freeBytes: Long? = null,
    /** What new programs could use without swapping (Linux MemAvailable). */
    val availableBytes: Long? = null,
    val swapTotalBytes: Long? = null,
    val swapFreeBytes: Long? = null,
)

@Serializable
data class Disk(val path: String, val totalBytes: Long, val freeBytes: Long, val usableBytes: Long)

@Serializable
data class ContainerLimits(
    /** Null when the container has no memory limit. */
    val memoryLimitBytes: Long? = null,
    val memoryUsedBytes: Long? = null,
    /** CPUs the container may use; null without a limit. */
    val cpuLimit: Double? = null,
)

@Serializable
data class JavaRuntime(val name: String, val vendor: String, val version: String, val uptimeSeconds: Long, val startedAt: String)

@Serializable
data class DatapackView(
    /** Such as `vanilla`, `file/dungeons-and-taverns.zip`, or `paper`. */
    val name: String,
    val title: String,
    val description: String? = null,
    val enabled: Boolean,
    val required: Boolean,
    /** `built_in`, `world`, `server`, or `feature`, as the server tells where it came from. */
    val source: String? = null,
)

/** Whether POST /server/shell runs commands here, and within which limits. */
@Serializable
data class ShellInfo(
    /** config.yml shell.enabled, which only someone on the host turns on. */
    val enabled: Boolean,
    /** `/bin/sh` or `cmd.exe`. */
    val shell: String,
    val defaultTimeoutSeconds: Int,
    val maxTimeoutSeconds: Int,
    /** Commands that may run at once. */
    val maxRunning: Int,
)

/** A command for POST /server/shell. */
@Serializable
data class ShellCommand(
    /** One line or several, as the shell reads them: /bin/sh on Linux and macOS, cmd.exe on Windows. */
    val command: String,
    /** 1–600; the command and every process it started die after this many seconds. */
    val timeoutSeconds: Int = 60,
    /** A folder inside the server folder to start in, with forward slashes; the server folder itself by default. */
    val cwd: String? = null,
)

/** What a shell command did. */
@Serializable
data class ShellResult(
    /** `/bin/sh` or `cmd.exe`. */
    val shell: String,
    /** Absent when the command ran out of time. */
    val exitCode: Int? = null,
    /** stdout and stderr together, in order; when longer than 64 KiB, the first and last 32 KiB with a note where the middle was cut. Tokens are blanked. */
    val output: String,
    val durationMs: Long,
    /** The command ran out of time and died, with every process it started. */
    val timedOut: Boolean,
    /** The middle of the output was cut. */
    val truncated: Boolean,
)
