package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.model.ApplyChange
import com.mairwunnx.worldapi.model.ApplyHow
import com.mairwunnx.worldapi.model.CommandInfo
import java.nio.file.Files
import java.nio.file.Path

/**
 * How a written file takes effect, for `FileWritten.apply`: rules by path, plus what each platform knows (the plugins'
 * folders and commands on Paper, the configs a mod loader reads again by itself). Null means no rule knows the file.
 * WorldAPI only tells; it never runs the command or restarts.
 */
object Apply {
    /** The game's own command that reads data packs again, new ones included. */
    const val RELOAD = "minecraft:reload"

    fun none(reason: String) = ApplyChange(ApplyHow.NONE, null, reason)
    fun command(command: String, reason: String) = ApplyChange(ApplyHow.COMMAND, command, reason)
    fun restart(reason: String) = ApplyChange(ApplyHow.RESTART, null, reason)

    /** Every platform's rules: lists the server applied itself, and a world's data packs. */
    fun shared(relative: String, root: Path, lists: Set<String>): ApplyChange? {
        if (relative.lowercase() in lists.map(String::lowercase)) return none("The server applies these lists itself as WorldAPI writes them.")
        val parts = relative.split('/')
        val at = parts.indexOfFirst { it.equals("datapacks", ignoreCase = true) }
        if (at >= 1 && parts.size > at + 1 && Files.isRegularFile(root.resolve(parts.take(at).joinToString("/")).resolve("level.dat"))) {
            return command(RELOAD, "The game reads data packs at start and on $RELOAD, which also enables new ones.")
        }
        return null
    }

    /** Files Paper and Bukkit read only at start. */
    private val PAPER_CONFIGS = setOf("server.properties", "bukkit.yml", "spigot.yml", "commands.yml", "help.yml", "permissions.yml")

    /**
     * Paper's rules: the server's configs and plugin jars need a restart; a file in a plugin's folder needs that
     * plugin's reload command when [commands] show one, else a restart. [plugins] maps each plugin to its folders,
     * relative to the server folder.
     */
    fun paper(relative: String, plugins: Map<String, List<String>>, commands: List<CommandInfo>, subcommands: Map<String, List<String>> = emptyMap()): ApplyChange? {
        val lower = relative.lowercase()
        if (lower in PAPER_CONFIGS || (lower.startsWith("config/paper-") && lower.endsWith(".yml")) || lower.matches(PAPER_WORLD)) {
            return restart("The server reads $relative at start.")
        }
        if (lower.startsWith("plugins/") && lower.count { it == '/' } == 1 && lower.endsWith(".jar")) {
            return restart("Paper loads plugins at start.")
        }
        val owner = owner(relative, plugins) ?: return null
        val reload = reloadCommand(commands, owner, subcommands)
        return if (reload != null) command(reload, "$owner reads its files at start and on /$reload.")
        else restart("$owner reads its files at start, and the server knows no reload command of it.")
    }

    /** The plugin whose folder holds [relative], from [plugins]' folders relative to the server folder. */
    fun owner(relative: String, plugins: Map<String, List<String>>): String? {
        val lower = relative.lowercase()
        return plugins.entries.firstOrNull { (_, folders) ->
            folders.any { folder -> lower == folder.lowercase() || lower.startsWith(folder.lowercase().trimEnd('/') + "/") }
        }?.key
    }

    private val PAPER_WORLD = Regex("[^/]+/paper-world\\.yml")

    /**
     * The mods' rules: what the loader reads again by itself when the file changes ([reloadsItself]) needs nothing; a
     * mod's config needs the mod's reload command when [commands] show one, as a plugin's does on Paper; server.properties,
     * the other configs, and mod jars need a restart. [mods] maps each mod's id, which its commands name as their source,
     * to its configs, relative to the server folder.
     */
    fun mods(relative: String, reloadsItself: Boolean, mods: Map<String, List<String>> = emptyMap(), commands: List<CommandInfo> = emptyList()): ApplyChange? {
        if (reloadsItself) return none("The mod loader reads this config again when the file changes; a value its mod marks as needing a restart still needs one.")
        val lower = relative.lowercase()
        if (lower == "server.properties") return restart("The server reads server.properties at start.")
        val owner = owner(relative, mods)
        val reload = owner?.let { reloadCommand(commands, it) }
        if (reload != null) return command(reload, "$owner reads its config at start and on /$reload.")
        if (lower.startsWith("config/")) return restart("A mod reads its config at start.")
        if (lower.startsWith("mods/") && lower.count { it == '/' } == 1 && lower.endsWith(".jar")) return restart("The loader loads mods at start.")
        return null
    }

    /**
     * A plugin's reload command among its commands: one of its own named like `mpreload`, or `reload` as a word in a
     * command's usage, such as `/mp (give|reload)`, or among its [subcommands] by name, which makes `mp reload`. A command
     * named after the plugin goes first. Usage is the plugin's text, so only the command's name and the word `reload` reach the answer.
     */
    fun reloadCommand(commands: List<CommandInfo>, owner: String, subcommands: Map<String, List<String>> = emptyMap()): String? {
        val own = commands.filter { it.source != null && it.source.equals(owner, ignoreCase = true) }
            .sortedBy { if (it.name.equals(owner, ignoreCase = true) || it.aliases.any { alias -> alias.equals(owner, ignoreCase = true) }) 0 else 1 }
        own.firstOrNull { it.name.length > RELOAD_WORD.length && it.name.lowercase().endsWith(RELOAD_WORD) }?.let { return it.name }
        return own.firstOrNull { command ->
            command.usage?.let { SUBCOMMAND.containsMatchIn(it.substringAfter(' ', "")) } == true ||
                subcommands[command.name].orEmpty().any { it.equals(RELOAD_WORD, ignoreCase = true) }
        }?.let { "${it.name} $RELOAD_WORD" }
    }

    private const val RELOAD_WORD = "reload"

    /** `reload` as a literal of its own: after a space, a bracket, or a bar, before one or the end. */
    private val SUBCOMMAND = Regex("(?:^|[\\s(\\[|])reload(?=$|[\\s)\\]|])", RegexOption.IGNORE_CASE)
}
