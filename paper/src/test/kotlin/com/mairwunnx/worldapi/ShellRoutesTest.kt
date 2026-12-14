package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.HttpServer
import com.mairwunnx.worldapi.config.Auth
import com.mairwunnx.worldapi.config.ShellSettings
import com.mairwunnx.worldapi.config.Token
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.routes.shellRoutes
import com.mairwunnx.worldapi.store.Audit
import com.mairwunnx.worldapi.ws.WebSocketHub
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.logging.Logger
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach

/** POST /server/shell over HTTP: host:execute and shell.enabled both, cwd inside the server folder, and the audit log. */
class ShellRoutesTest {
    private val owner = "owner-token-0123456789"
    private val writer = "writer-token-0123456789"
    private val config = WorldApiConfig(
        auth = Auth(tokens = listOf(Token("owner", owner, listOf("owner")), Token("writer", writer, listOf("admin", "files:write")))),
        shell = ShellSettings(enabled = true),
    )

    @BeforeEach
    fun unixOnly() = assumeFalse(System.getProperty("os.name").startsWith("Windows"), "These commands are for /bin/sh")

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject
    private fun code(body: String) = json(body)["error"]!!.jsonObject["code"]!!.jsonPrimitive.content

    private fun test(config: WorldApiConfig = this.config, block: suspend ApplicationTestBuilder.(TestApi) -> Unit) = TestApi(config).use { fake ->
        val hub = WebSocketHub(fake.ref::get, { null }) { _, _ -> emptyList() }
        testApplication {
            application { HttpServer(fake.api, shellRoutes, hub, Logger.getAnonymousLogger()).configure(this) }
            block(fake)
        }
    }

    private suspend fun ApplicationTestBuilder.shell(token: String, vararg fields: Pair<String, Any>) = client.post("/api/v1/server/shell") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(JsonObject(fields.associate { (key, value) -> key to if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString()) }).toString())
    }

    @Test
    fun `runs a command in the server folder`() = test { fake ->
        fake.root.resolve("server.properties").writeText("motd=hi")
        val response = shell(owner, "command" to "ls server.properties && echo $owner")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = json(response.bodyAsText())
        assertEquals("/bin/sh", body["shell"]!!.jsonPrimitive.content)
        assertEquals("0", body["exitCode"]!!.jsonPrimitive.content)
        assertEquals("server.properties\n[token]\n", body["output"]!!.jsonPrimitive.content)
        assertEquals("false", body["timedOut"]!!.jsonPrimitive.content)
    }

    @Test
    fun `cwd starts in a folder inside, never outside or in WorldAPI's own`() = test { fake ->
        fake.root.resolve("plugins/Some").createDirectories()
        val inside = shell(owner, "command" to "pwd", "cwd" to "plugins/Some")
        assertEquals(HttpStatusCode.OK, inside.status)
        assertContains(json(inside.bodyAsText())["output"]!!.jsonPrimitive.content, "plugins/Some")
        assertEquals("invalid_path", code(shell(owner, "command" to "pwd", "cwd" to "../").bodyAsText()))
        assertEquals("file_denied", code(shell(owner, "command" to "pwd", "cwd" to "plugins/WorldAPI").bodyAsText()))
        assertEquals("folder_not_found", code(shell(owner, "command" to "pwd", "cwd" to "nowhere").bodyAsText()))
    }

    @Test
    fun `needs host execute, and shell enabled on top`() {
        test {
            val refused = shell(writer, "command" to "echo hi")
            assertEquals(HttpStatusCode.Forbidden, refused.status)
            assertEquals("missing_scope", code(refused.bodyAsText()))
            assertContains(refused.bodyAsText(), "host:execute")
        }
        test(config.copy(shell = ShellSettings())) {
            val off = shell(owner, "command" to "echo hi")
            assertEquals(HttpStatusCode.Forbidden, off.status)
            assertEquals("shell_disabled", code(off.bodyAsText()))
            assertContains(off.bodyAsText(), "shell.enabled")
        }
    }

    @Test
    fun `tells whether the shell is on, to host execute only`() {
        test {
            val info = json(client.get("/api/v1/server/shell") { bearerAuth(owner) }.bodyAsText())
            assertEquals("true", info["enabled"]!!.jsonPrimitive.content)
            assertEquals("/bin/sh", info["shell"]!!.jsonPrimitive.content)
            assertEquals("600", info["maxTimeoutSeconds"]!!.jsonPrimitive.content)
            assertEquals("missing_scope", code(client.get("/api/v1/server/shell") { bearerAuth(writer) }.bodyAsText()))
        }
        test(config.copy(shell = ShellSettings())) {
            assertEquals("false", json(client.get("/api/v1/server/shell") { bearerAuth(owner) }.bodyAsText())["enabled"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `checks the timeout and the command`() = test {
        assertEquals(HttpStatusCode.BadRequest, shell(owner, "command" to "echo", "timeoutSeconds" to 0).status)
        assertEquals(HttpStatusCode.BadRequest, shell(owner, "command" to "echo", "timeoutSeconds" to 601).status)
        assertEquals(HttpStatusCode.BadRequest, shell(owner, "command" to "  ").status)
        val timedOut = json(shell(owner, "command" to "echo start; sleep 30", "timeoutSeconds" to 1).bodyAsText())
        assertEquals("true", timedOut["timedOut"]!!.jsonPrimitive.content)
        assertEquals(null, timedOut["exitCode"])
    }

    @Test
    fun `the audit log keeps the command without tokens, its exit code, and its time`() = test { fake ->
        assertEquals(HttpStatusCode.OK, shell(owner, "command" to "curl -H 'Authorization: Bearer $owner' x; exit 2").status)
        kotlinx.coroutines.delay(200)
        val rows = fake.store.read { Audit.selectAll().map { Triple(it[Audit.target], it[Audit.status], it[Audit.detail]) } }
        assertEquals(1, rows.size)
        val (target, status, detail) = rows.single()
        assertEquals("curl -H 'Authorization: Bearer [token]' x; exit 2", target)
        assertEquals(200, status)
        assertContains(detail!!, Regex("^exit 2, \\d+ ms$"))
    }
}
