package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.admin.AdminAccounts
import com.mairwunnx.worldapi.admin.Icons
import com.mairwunnx.worldapi.bukkit.isVanished
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.events.EventBus
import com.mairwunnx.worldapi.events.Vanished
import com.mairwunnx.worldapi.extensions.Extensions
import com.mairwunnx.worldapi.files.ServerFiles
import com.mairwunnx.worldapi.script.ScriptManager
import com.mairwunnx.worldapi.stats.Experience
import com.mairwunnx.worldapi.stats.Statistics
import com.mairwunnx.worldapi.stats.Tamed
import com.mairwunnx.worldapi.store.History
import com.mairwunnx.worldapi.tokens.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import org.bukkit.Keyed
import org.bukkit.Server
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** [WorldApi] on Paper: the shared services plus the Bukkit server and what reads it. */
class PaperApi(
    val server: Server,
    main: MainThread,
    history: History,
    bus: EventBus,
    override val statistics: Statistics,
    experience: Experience,
    override val scripts: ScriptManager,
    tokens: TokenStore,
    configRef: AtomicReference<WorldApiConfig>,
    version: String,
    vanished: Vanished = Vanished(),
    extensions: Extensions = Extensions(bus, main, java.util.logging.Logger.getLogger("WorldAPI")),
    tamed: Tamed,
    accounts: AdminAccounts,
    icons: Icons? = null,
    files: ServerFiles = ServerFiles(Path.of(""), Path.of("plugins", "WorldAPI"), Path.of("plugins", "WorldAPI", "backups")),
    override val dataFolder: Path = Path.of("plugins", "WorldAPI"),
    /** The server's commands for GET /server/commands, rebuilt when plugins come and go. */
    val commands: com.mairwunnx.worldapi.commands.PaperCommands = com.mairwunnx.worldapi.commands.PaperCommands(server),
    webhooks: com.mairwunnx.worldapi.webhooks.Webhooks = com.mairwunnx.worldapi.webhooks.Webhooks(configRef::get, version, java.util.logging.Logger.getLogger("WorldAPI")),
) : WorldApi(main, history, bus, tokens, configRef, version, vanished, extensions, tamed, experience, accounts, icons, files, webhooks) {
    /** A restart with a countdown, scheduled through POST /server/restart. */
    val restart by lazy { paperRestart(server, main, CoroutineScope(SupervisorJob() + Dispatchers.Default), bootId = boot.id, stopping = ::stopping) }

    override fun notEnabled() = server.pluginManager.plugins.filterNot { it.isEnabled }.map { it.name }.sorted()

    override val changes = com.mairwunnx.worldapi.changes.Changes<org.bukkit.block.BlockState> { config.limits.undoBlocks }

    override suspend fun playerName(uuid: UUID): String? = main.call { server.getOfflinePlayer(uuid).name }

    override suspend fun online() = main.call { server.onlinePlayers.map { it.uniqueId to it.isVanished() } }

    override val serverConfigs = listOf(
        "server.properties", "bukkit.yml", "spigot.yml", "config/paper-global.yml", "config/paper-world-defaults.yml",
        "commands.yml", "help.yml", "permissions.yml", "ops.json", "whitelist.json", "banned-players.json", "banned-ips.json",
    )

    override val configNote = "Saved. No rule here knows who reads this file: restart, or reload the plugin that reads it, if the change doesn't show."

    /**
     * Paper's rules need each plugin's folder and the commands the server knows, read on the server thread. A plugin
     * command's usage often names no subcommands, so the owner's commands also say theirs through the console's tab
     * completion, as when someone presses Tab after `/plan `.
     */
    override suspend fun applyFor(file: Path, relative: String): com.mairwunnx.worldapi.model.ApplyChange? {
        super.applyFor(file, relative)?.let { return it }
        val found = runCatching {
            main.call {
                val folders = server.pluginManager.plugins.associate { it.name to listOf(files.relative(it.dataFolder.toPath())) }
                val known = commands.catalog().commands
                val owner = com.mairwunnx.worldapi.files.Apply.owner(relative, folders)
                val subcommands = known.filter { owner != null && it.source.equals(owner, ignoreCase = true) }.associate { info ->
                    info.name to runCatching { server.commandMap.getCommand(info.name)?.tabComplete(server.consoleSender, info.name, arrayOf("")).orEmpty() }.getOrDefault(emptyList())
                }
                Triple(folders, known, subcommands)
            }
        }.getOrNull() ?: return com.mairwunnx.worldapi.files.Apply.paper(relative, emptyMap(), emptyList())
        return com.mairwunnx.worldapi.files.Apply.paper(relative, found.first, found.second, found.third)
    }

    override suspend fun worldFolders() = main.call { server.worlds.map { it.worldFolder.toPath().toAbsolutePath().normalize() } }

    override val yaml = com.mairwunnx.worldapi.files.BukkitYaml

    override suspend fun configFolders() = main.call { server.pluginManager.plugins.associate { it.name to listOf(it.dataFolder.toPath()) } }

    override suspend fun applyList(file: String, text: String) = main.call { com.mairwunnx.worldapi.files.ServerLists.apply(server, file, text) }

    override suspend fun calendar() = main.call {
        server.worlds.first().fullTime / 24_000 + 1 to server.offlinePlayers.map { it.firstPlayed }.filter { it > 0 }.minOrNull()
    }

    override fun registryKeys(registry: String): List<String> {
        val key = REGISTRY_KEYS[registry] ?: return emptyList()
        return RegistryAccess.registryAccess().getRegistry(key).keyStream().map { it.asString() }.toList()
    }
}

/** Paper's keys for [com.mairwunnx.worldapi.routes.REGISTRIES]. */
private val REGISTRY_KEYS: Map<String, RegistryKey<out Keyed>> = mapOf(
    "item" to RegistryKey.ITEM, "block" to RegistryKey.BLOCK, "entity_type" to RegistryKey.ENTITY_TYPE, "mob_effect" to RegistryKey.MOB_EFFECT,
    "enchantment" to RegistryKey.ENCHANTMENT, "potion" to RegistryKey.POTION, "biome" to RegistryKey.BIOME, "structure" to RegistryKey.STRUCTURE,
    "sound_event" to RegistryKey.SOUND_EVENT, "particle_type" to RegistryKey.PARTICLE_TYPE, "villager_profession" to RegistryKey.VILLAGER_PROFESSION,
    "attribute" to RegistryKey.ATTRIBUTE, "damage_type" to RegistryKey.DAMAGE_TYPE,
)

/** [Restart] on Paper: a gold broadcast, then players and worlds saved before the server shuts down. */
fun paperRestart(server: Server, main: MainThread, scope: CoroutineScope, secondMillis: Long = 1_000, bootId: String? = null, stopping: () -> Unit = {}) = Restart(
    main, scope,
    { text -> server.broadcast(net.kyori.adventure.text.Component.text(text, net.kyori.adventure.text.format.NamedTextColor.GOLD)) },
    {
        server.savePlayers()
        server.worlds.forEach { it.save() }
        server.shutdown()
    },
    secondMillis,
    bootId,
    stopping,
)
