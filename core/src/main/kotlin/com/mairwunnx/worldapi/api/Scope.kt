package com.mairwunnx.worldapi.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** One permission. Tokens and accounts hold them directly or through groups (config.yml `auth.groups`). */
@Serializable(with = ScopeSerializer::class)
enum class Scope(val id: String, val description: String) {
    SERVER_READ("server:read", "Server, worlds, blocks, entities, plugins, and performance"),
    PLAYERS_READ("players:read", "Players, statistics, advancements, sessions, and leaderboards"),
    PLAYERS_PRIVATE("players:private", "Coordinates, inventories, ender chests, containers, and death places, and with files:read a world's player files"),
    EVENTS_READ("events:read", "Event history and the WebSocket"),
    CHAT_READ("chat:read", "Chat in the history and on the WebSocket"),
    LOGS_READ("logs:read", "Console lines, the live console, players' commands, and files under logs/"),
    SYSTEM_READ("system:read", "The host: memory, disk, CPU, and container limits"),
    WORLD_WRITE("world:write", "Blocks, containers, entities, time, weather, rules, and the border"),
    PLAYERS_WRITE("players:write", "Player state, inventories, teleports, effects, and messages"),
    PLAYERS_MODERATE("players:moderate", "Kicks, bans, the whitelist, the operator list, vanished players, and IP addresses"),
    SERVER_CONSOLE("server:console", "Console commands and making operators; it reaches as far as owner"),
    COMMANDS_READ("commands:read", "The server's commands: names, aliases, plugins, descriptions, and usage"),
    SERVER_CONTROL("server:control", "Saving, restarting, and stopping the server, and world seeds"),
    FILES_READ("files:read", "Server files"),
    FILES_WRITE("files:write", "Changing server files; only the owner group has it unless you add it"),
    TOKENS_MANAGE("tokens:manage", "Tokens, accounts, and the audit log"),
    WEBHOOKS_MANAGE("webhooks:manage", "Webhooks: events sent to Discord, Slack, Telegram, and other services"),

    /** Load and run Java code on the server. Only the owner group has it: it reaches past every other limit. */
    CODE("code", "Java scripts: arbitrary code on the server"),

    /** Code on the host outside the game: only the owner group has it, like [CODE]. */
    HOST_EXECUTE("host:execute", "Code on the host: shell commands, and writing, moving, or deleting jars and other programs"),
    ;

    companion object {
        private val byId = entries.associateBy { it.id }

        fun of(id: String): Scope? = byId[id]

        /** What 2.x scopes meant, so old tokens keep the access they had. */
        val legacy: Map<String, Set<Scope>> = mapOf(
            "read" to setOf(SERVER_READ, PLAYERS_READ, PLAYERS_PRIVATE, EVENTS_READ, CHAT_READ),
            "write:world" to setOf(WORLD_WRITE),
            "write:players" to setOf(PLAYERS_WRITE),
        )

        /** What anonymous clients may ever have; privacy settings and the path list narrow it further. */
        val anonymous = setOf(SERVER_READ, PLAYERS_READ, EVENTS_READ)

        /** The groups a fresh config.yml has. */
        val defaultGroups: Map<String, List<String>> = linkedMapOf(
            "viewer" to listOf("server:read", "players:read", "players:private", "events:read", "chat:read"),
            "moderator" to listOf("viewer", "logs:read", "commands:read", "players:write", "players:moderate"),
            "admin" to (entries - setOf(FILES_WRITE, CODE, HOST_EXECUTE)).map { it.id },
            "owner" to entries.map { it.id },
        )

        /**
         * Permissions added after a release, with the groups that gain them while they still list exactly what that
         * release shipped. A config.yml spells admin and owner out, so without this a new permission would reach no one
         * who kept the defaults, and a group someone changed stays as they left it.
         */
        private val added: List<Pair<Scope, Set<String>>> = listOf(
            WEBHOOKS_MANAGE to setOf("admin", "owner"),
            HOST_EXECUTE to setOf("owner"),
        )

        /**
         * [groups] as the running version reads them: see [added]. Oldest first, each compared with what the release before
         * it shipped, so a group kept since 4.2 gains every permission added since. Nothing is written back to config.yml.
         */
        fun upgrade(groups: Map<String, List<String>>): Map<String, List<String>> = groups.mapValues { (name, members) ->
            var result = members
            added.forEachIndexed { index, (scope, gaining) ->
                val later = added.drop(index).map { it.first.id }.toSet()
                val shipped = defaultGroups[name]?.filter { it !in later }
                if (name in gaining && scope.id !in result && shipped != null && result.toSet() == shipped.toSet()) result = result + scope.id
            }
            result
        }
    }
}

/** Scopes go over the wire by id, such as `players:read`. */
object ScopeSerializer : KSerializer<Scope> {
    override val descriptor = PrimitiveSerialDescriptor("Scope", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Scope) = encoder.encodeString(value.id)
    override fun deserialize(decoder: Decoder): Scope = decoder.decodeString().let { Scope.of(it) ?: throw IllegalArgumentException("Unknown scope $it") }
}

/**
 * Turns a list of permissions and group names into permissions. Groups may name other groups.
 * The 2.x names `read`, `write:world`, and `write:players` keep their old meaning; `admin` is a
 * group and `code` a permission, as before.
 */
class Groups(private val groups: Map<String, List<String>>) {
    fun resolve(names: Collection<String>, unknown: (String) -> Unit = {}): Set<Scope> {
        val result = mutableSetOf<Scope>()
        fun visit(name: String, path: List<String>) {
            Scope.of(name)?.let { result += it; return }
            groups[name]?.let { members ->
                require(name !in path) { "Group $name includes itself: ${(path + name).joinToString(" → ")}" }
                members.forEach { visit(it, path + name) }
                return
            }
            Scope.legacy[name]?.let { result += it; return }
            unknown(name)
        }
        names.forEach { visit(it, emptyList()) }
        return result
    }

    fun contains(name: String) = name in groups || Scope.of(name) != null || name in Scope.legacy

    val names: Set<String> get() = groups.keys

    /** Throws on a cycle or an unknown member, so a broken config.yml fails to load instead of granting less. */
    fun validate() = groups.keys.forEach { group ->
        resolve(listOf(group)) { throw IllegalArgumentException("Group $group names $it, which is neither a permission nor a group") }
    }
}

/** Who made a request. `key` identifies the client for rate limits; it is never the token itself. */
data class Principal(val name: String, val scopes: Set<Scope>, val key: String) {
    /** By the key, not the name: a token may be called “anonymous” too. */
    val anonymous get() = key.startsWith(ANONYMOUS_KEY)

    fun has(scope: Scope) = scope in scopes

    companion object {
        const val ANONYMOUS = "anonymous"
        private const val ANONYMOUS_KEY = "ip:"
        fun anonymous(address: String) = Principal(ANONYMOUS, Scope.anonymous, "$ANONYMOUS_KEY$address")
    }
}
