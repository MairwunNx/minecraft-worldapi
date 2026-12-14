package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.HttpServer
import com.mairwunnx.worldapi.config.Auth
import com.mairwunnx.worldapi.config.Token
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.routes.manageRoutes
import com.mairwunnx.worldapi.routes.serverRoutes
import com.mairwunnx.worldapi.store.Audit
import com.mairwunnx.worldapi.ws.WebSocketHub
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Revoking takes as much as issuing, and a refused console command still shows in the audit log. */
class RevokeAndAuditTest {
    private val admin = "admin-token-0123456789"
    private val owner = "owner-token-0123456789"
    private val config = WorldApiConfig(
        auth = Auth(tokens = listOf(Token("helper", admin, listOf("admin")), Token("owner", owner, listOf("owner")))),
    )

    private fun code(body: String) = Json.parseToJsonElement(body).jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.content

    private fun test(block: suspend ApplicationTestBuilder.(TestApi) -> Unit) = TestApi(config).use { fake ->
        val hub = WebSocketHub(fake.ref::get, { null }) { _, _ -> emptyList() }
        val routes = manageRoutes + serverRoutes.filter { it.path == "/server/commands" }
        testApplication {
            application { HttpServer(fake.api, routes, hub, Logger.getAnonymousLogger()).configure(this) }
            block(fake)
        }
    }

    @Test
    fun `nobody revokes a token stronger than their own`() = test { fake ->
        fake.api.tokens.issue("strong", listOf("owner"), "test", null)
        fake.api.tokens.issue("weak", listOf("viewer"), "test", null)
        val strong = client.delete("/api/v1/tokens/strong") { bearerAuth(admin) }
        assertEquals(HttpStatusCode.Forbidden, strong.status)
        assertEquals("cannot_grant", code(strong.bodyAsText()))
        assertTrue(fake.api.tokens.tokens.any { it.name == "strong" })
        assertTrue(client.delete("/api/v1/tokens/weak") { bearerAuth(admin) }.status.isSuccess())
        assertTrue(client.delete("/api/v1/tokens/strong") { bearerAuth(owner) }.status.isSuccess())
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/v1/tokens/strong") { bearerAuth(owner) }.status)
    }

    @Test
    fun `a refused worldapi command lands in the audit log with its text`() = test { fake ->
        val command = "lp user Steve permission set worldapi.admin true"
        val response = client.post("/api/v1/server/commands") { bearerAuth(owner); contentType(ContentType.Application.Json); setBody("""{"command":"$command"}""") }
        assertEquals(HttpStatusCode.Forbidden, response.status)
        kotlinx.coroutines.delay(200)
        val rows = fake.store.read { Audit.selectAll().map { Triple(it[Audit.target], it[Audit.status], it[Audit.detail]) } }
        assertEquals(listOf(Triple("lp", 403, command)), rows)
    }
}
