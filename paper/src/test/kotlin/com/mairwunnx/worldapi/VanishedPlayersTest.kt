package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.HttpServer
import com.mairwunnx.worldapi.config.Auth
import com.mairwunnx.worldapi.config.Token
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.events.ApiEvent
import com.mairwunnx.worldapi.events.EventBus
import com.mairwunnx.worldapi.events.Topic
import com.mairwunnx.worldapi.events.Vanished
import com.mairwunnx.worldapi.events.killerIds
import com.mairwunnx.worldapi.events.sleepingCount
import com.mairwunnx.worldapi.events.visibleNames
import com.mairwunnx.worldapi.model.PlayerRef
import com.mairwunnx.worldapi.routes.playerDataRoutes
import com.mairwunnx.worldapi.routes.worldRoutes
import com.mairwunnx.worldapi.store.History
import com.mairwunnx.worldapi.ws.WebSocketHub
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bukkit.NamespacedKey
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.advancement.Advancement
import org.bukkit.advancement.AdvancementProgress
import org.bukkit.entity.Player
import org.bukkit.metadata.MetadataValue
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.UUID
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Vanished players look offline to clients without players:moderate, in routes and in what events name or count. */
class VanishedPlayersTest {
    private val viewer = "viewer-token-0123456789"
    private val moderator = "moderator-token-0123456789"
    private val config = WorldApiConfig(
        auth = Auth(tokens = listOf(Token("viewer", viewer, listOf("viewer")), Token("mod", moderator, listOf("moderator")))),
    )

    private val folder: File = Files.createTempDirectory("worldapi-world").toFile()
    private val diamonds = proxy<Advancement> { method, _ ->
        when (method.name) {
            "getKey" -> NamespacedKey.fromString("minecraft:story/mine_diamond")
            "getCriteria" -> listOf("diamond")
            else -> null
        }
    }

    // Online, nothing done yet: the saved file is older.
    private val progress = proxy<AdvancementProgress> { method, _ ->
        when (method.name) {
            "isDone" -> false
            "getAwardedCriteria" -> emptyList<String>()
            "getRemainingCriteria" -> listOf("diamond")
            else -> null
        }
    }

    private val ghost = player("Ghost", vanished = true, sleeping = true)
    private val steve = player("Steve", sleeping = true)
    private val alex = player("Alex")
    private val players = listOf(ghost, steve, alex)

    private val world: World = proxy { method, _ ->
        when (method.name) {
            "getName" -> "world"
            "getKey" -> NamespacedKey.minecraft("overworld")
            "getEnvironment" -> World.Environment.NORMAL
            "getPlayers" -> players
            "getWorldFolder" -> folder
            else -> null
        }
    }

    private val server: Server = proxy { method, args ->
        when (method.name) {
            "getPlayer" -> players.firstOrNull { it.uniqueId == args?.get(0) || it.name == args?.get(0) }
            "getPlayerExact" -> players.firstOrNull { it.name == args?.get(0) }
            "getOfflinePlayer" -> players.firstOrNull { it.uniqueId == args?.get(0) }
            "getOnlinePlayers" -> players
            "getWorlds" -> listOf(world)
            "advancementIterator" -> listOf(diamonds).iterator()
            else -> null
        }
    }

    private inline fun <reified T> proxy(crossinline answer: (Method, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) {
                "equals" -> self === args?.get(0)
                "hashCode" -> System.identityHashCode(self)
                "toString" -> T::class.java.simpleName
                else -> answer(method, args) ?: empty(method.returnType)
            }
        } as T

    private fun empty(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Double.TYPE -> 0.0
        java.lang.Float.TYPE -> 0f
        String::class.java -> ""
        List::class.java, Collection::class.java -> emptyList<Any>()
        Set::class.java -> emptySet<Any>()
        else -> if (type.isArray) java.lang.reflect.Array.newInstance(type.componentType, 0) else null
    }

    private fun player(name: String, vanished: Boolean = false, sleeping: Boolean = false): Player {
        val uuid = UUID.nameUUIDFromBytes(name.toByteArray())
        val flag = proxy<MetadataValue> { method, _ -> if (method.name == "asBoolean") true else null }
        lateinit var self: Player
        self = proxy<Player> { method, args ->
            when (method.name) {
                "getUniqueId" -> uuid
                "getName" -> name
                "getMetadata" -> if (vanished && args?.get(0) == "vanished") listOf(flag) else emptyList<MetadataValue>()
                "isSleeping" -> sleeping
                "isOnline", "hasPlayedBefore" -> true
                "getPlayer" -> self
                "getServer" -> server
                "getAdvancementProgress" -> progress
                else -> null
            }
        }
        return self
    }

    private fun test(block: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit) {
        val ref = java.util.concurrent.atomic.AtomicReference(config)
        val store = sqliteStore(Files.createTempFile("worldapi", ".db"))
        val history = History(store)
        val bus = EventBus(history) { false }
        val main = com.mairwunnx.worldapi.core.MainThread.Immediate
        val webhooks = com.mairwunnx.worldapi.webhooks.Webhooks(ref::get, "test", Logger.getAnonymousLogger(), com.mairwunnx.worldapi.webhooks.WebhookStore(store).apply { load() })
        val api = com.mairwunnx.worldapi.core.PaperApi(
            server, main, history, bus,
            com.mairwunnx.worldapi.stats.Statistics(server, main),
            com.mairwunnx.worldapi.stats.Experience(store),
            com.mairwunnx.worldapi.script.ScriptManager(fakePlugin(), bus, ref::get, Logger.getAnonymousLogger()),
            com.mairwunnx.worldapi.tokens.TokenStore(Files.createTempDirectory("worldapi").resolve("tokens.yml")), ref, "test",
            tamed = com.mairwunnx.worldapi.stats.Tamed(store),
            accounts = com.mairwunnx.worldapi.admin.AdminAccounts(store),
            webhooks = webhooks,
        )
        try {
            val hub = WebSocketHub(ref::get, { null }) { _, _ -> emptyList() }
            testApplication {
                application { HttpServer(api, playerDataRoutes + worldRoutes, hub, Logger.getAnonymousLogger()).configure(this) }
                block()
            }
        } finally {
            webhooks.close()
            store.close()
        }
    }

    private fun saved(kind: String, text: String) {
        val dir = File(folder, "players/$kind").apply { mkdirs() }
        File(dir, "${ghost.uniqueId}.json").writeText(text)
    }

    @Test
    fun `worlds count only the players a client may see`() = test {
        suspend fun count(token: String) =
            Json.parseToJsonElement(client.get("/api/v1/worlds") { bearerAuth(token) }.bodyAsText()).jsonArray[0].jsonObject["players"]!!.jsonPrimitive.int
        assertEquals(2, count(viewer))
        assertEquals(3, count(moderator))
    }

    @Test
    fun `a vanished player's statistics come from the saved file, as an offline player's`() = test {
        saved("stats", """{"stats":{"minecraft:mined":{"minecraft:stone":5}}}""")
        val body = Json.parseToJsonElement(client.get("/api/v1/players/Ghost/statistics") { bearerAuth(viewer) }.bodyAsText()).jsonObject
        assertFalse(body["live"]!!.jsonPrimitive.boolean)
        assertEquals(5, body["stats"]!!.jsonObject["minecraft:mined"]!!.jsonObject["minecraft:stone"]!!.jsonPrimitive.int)
    }

    @Test
    fun `a vanished player's advancements come from the saved file unless the client sees them`() = test {
        saved("advancements", """{"minecraft:story/mine_diamond":{"criteria":{"diamond":"2026-10-11 17:03:12 +0200"},"done":true}}""")
        suspend fun done(token: String) =
            Json.parseToJsonElement(client.get("/api/v1/players/Ghost/advancements") { bearerAuth(token) }.bodyAsText())
                .jsonObject["advancements"]!!.jsonArray.single().jsonObject["done"]!!.jsonPrimitive.boolean
        assertTrue(done(viewer))
        assertFalse(done(moderator))
    }

    @Test
    fun `events name and count no vanished players`() {
        assertEquals(listOf("Alex", "Steve"), visibleNames(players))
        // Steve and Ghost sleep: Ghost stays out of the count, a player entering a bed counts at once, and one leaving doesn't.
        assertEquals(1, sleepingCount(players, steve, entering = true))
        assertEquals(2, sleepingCount(players, alex, entering = true))
        assertEquals(0, sleepingCount(players, steve, entering = false))
        assertEquals(setOf(ghost.uniqueId.toString()), killerIds(ghost))
        assertEquals(emptySet(), killerIds(null))
    }

    @Test
    fun `a death by a vanished killer is hidden`() = sqliteStore(Files.createTempFile("worldapi", ".db")).use { store ->
        val marked = mutableListOf<ApiEvent>()
        val bus = EventBus(History(store), Vanished().apply { add(ghost.uniqueId) }) { false }.apply { subscribe { marked += it } }
        val death = ApiEvent(Topic.PLAYER_DEATH, JsonObject(emptyMap()), PlayerRef(steve.uniqueId.toString(), "Steve"), "world")
        bus.publish(death.copy(others = killerIds(ghost)))
        bus.publish(death.copy(others = killerIds(alex)))
        assertEquals(listOf(true, false), marked.map { it.hidden })
    }
}
