package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.admin.AdminAccounts
import com.mairwunnx.worldapi.admin.Icons
import com.mairwunnx.worldapi.commands.ModCommands
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.events.EventBus
import com.mairwunnx.worldapi.events.Vanished
import com.mairwunnx.worldapi.extensions.Extensions
import com.mairwunnx.worldapi.files.LineYaml
import com.mairwunnx.worldapi.files.ModLists
import com.mairwunnx.worldapi.files.ServerFiles
import com.mairwunnx.worldapi.modcore.Loader
import com.mairwunnx.worldapi.script.Scripts
import com.mairwunnx.worldapi.stats.Experience
import com.mairwunnx.worldapi.stats.ModStatistics
import com.mairwunnx.worldapi.stats.Tamed
import com.mairwunnx.worldapi.store.History
import com.mairwunnx.worldapi.tokens.TokenStore
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.level.storage.LevelResource

/**
 * [WorldApi] on Fabric and NeoForge: the shared services plus the game's server, for a dedicated server or the one
 * under a singleplayer world. One lives as long as its server; a singleplayer game makes a new one for every world.
 */
class ModApi(
    val server: MinecraftServer,
    val loader: Loader,
    main: MainThread,
    history: History,
    bus: EventBus,
    override val statistics: ModStatistics,
    experience: Experience,
    tokens: TokenStore,
    configRef: AtomicReference<WorldApiConfig>,
    vanished: Vanished,
    extensions: Extensions,
    tamed: Tamed,
    accounts: AdminAccounts,
    icons: Icons?,
    files: ServerFiles,
    /** Ticks per second, measured here: the game keeps no averages of its own. */
    val ticks: TickRate,
    webhooks: com.mairwunnx.worldapi.webhooks.Webhooks,
    /** The world's `worldapi` folder: its database, tokens, and last startup report travel with the save. */
    override val dataFolder: Path,
) : WorldApi(main, history, bus, tokens, configRef, loader.version, vanished, extensions, tamed, experience, accounts, icons, files, webhooks) {
    val commands = ModCommands(server, loader)

    override val changes = com.mairwunnx.worldapi.changes.Changes<com.mairwunnx.worldapi.game.BlockCopy> { config.limits.undoBlocks }

    /** A restart with a countdown; a singleplayer world has nothing to bring it back, so it refuses one. */
    val restart by lazy {
        Restart(main, CoroutineScope(SupervisorJob() + Dispatchers.Default), { text ->
            server.playerList.broadcastSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD), false)
        }, {
            server.playerList.saveAll()
            server.saveAllChunks(true, true, true)
            server.halt(false)
        }, bootId = boot.id, stopping = ::stopping)
    }

    /** Whether this is the server under a singleplayer world, opened to LAN or not. */
    override val integrated: Boolean get() = server.isSingleplayer

    override val scripts: Scripts? = null

    override suspend fun playerName(uuid: UUID): String? = main.call {
        server.playerList.getPlayer(uuid)?.gameProfile?.name() ?: server.services().nameToIdCache().get(uuid).map { it.name() }.orElse(null)
    }

    override suspend fun online() = main.call { server.playerList.players.map { it.uuid to loader.vanished(it) } }

    override suspend fun calendar() = main.call {
        val overworld = server.getLevel(Level.OVERWORLD) ?: server.allLevels.first()
        overworld.defaultClockTime / 24_000 + 1 to firstPlayed()
    }

    override fun registryKeys(registry: String): List<String> =
        server.registryAccess().lookup(ResourceKey.createRegistryKey<Any>(Identifier.withDefaultNamespace(registry)))
            .map { lookup -> lookup.keySet().map { it.toString() } }.orElse(emptyList())

    /** When the first player first joined: the oldest playerdata file, since the game keeps no first-join time. */
    private fun firstPlayed(): Long? {
        val folder = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
        if (!Files.isDirectory(folder)) return null
        return Files.list(folder).use { stream ->
            stream.filter { it.name.endsWith(".dat") }.map {
                runCatching { Files.readAttributes(it, java.nio.file.attribute.BasicFileAttributes::class.java).creationTime().toMillis() }.getOrDefault(0L)
            }.toList()
        }.filter { it > 0 }.minOrNull()
    }

    override val serverConfigs: List<String>
        get() = listOf("server.properties", "ops.json", "whitelist.json", "banned-players.json", "banned-ips.json") + loader.serverConfigs

    override val configNote = "Saved. No rule here knows who reads this file: restart if the change doesn't show."

    /**
     * The mods' rules, with the configs the loader reads again by itself, and each mod's configs by its id with the
     * commands the server knows, for a mod's reload command. Brigadier's usage already shows a command's subcommands.
     */
    override suspend fun applyFor(file: Path, relative: String): com.mairwunnx.worldapi.model.ApplyChange? {
        super.applyFor(file, relative)?.let { return it }
        val watched = runCatching { loader.reloadsItself().map(::real).toSet() }.getOrDefault(emptySet())
        val mods = runCatching { configRoots().mapValues { (_, roots) -> roots.map(files::relative) } }.getOrDefault(emptyMap())
        val known = runCatching { main.call { commands.catalog().commands } }.getOrDefault(emptyList())
        return com.mairwunnx.worldapi.files.Apply.mods(relative, real(file) in watched, mods, known)
    }

    private fun real(path: Path): Path = runCatching { path.toRealPath() }.getOrDefault(path.toAbsolutePath().normalize())

    override suspend fun worldFolders() = main.call {
        val save = server.getWorldPath(LevelResource.ROOT)
        (listOf(save) + server.allLevels.map { DimensionType.getStorageFolder(it.dimension(), save) }).map { it.toAbsolutePath().normalize() }.distinct()
    }

    override val yaml = LineYaml

    override suspend fun configFolders(): Map<String, List<Path>> {
        val names = loader.mods().associate { it.id to it.name }
        return configRoots().mapKeys { (id, _) -> names[id] ?: id }
    }

    /** Each mod's configs by its id: what config/ holds under its id, as a folder or a file named `id.*` or `id-*`. */
    private fun configRoots(): Map<String, List<Path>> {
        val config = loader.config
        return loader.mods().associate { mod ->
            val roots = runCatching {
                Files.list(config).use { stream -> stream.filter { it.name == mod.id || it.name.startsWith("${mod.id}.") || it.name.startsWith("${mod.id}-") }.toList() }
            }.getOrDefault(emptyList())
            mod.id to roots
        }
    }

    override suspend fun applyList(file: String, text: String) = main.call { ModLists.apply(server, file, text) }
}
