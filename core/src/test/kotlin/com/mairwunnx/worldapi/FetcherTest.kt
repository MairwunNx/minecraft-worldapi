package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.files.Fetcher
import com.mairwunnx.worldapi.webhooks.Addresses
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** POST /files/fetch's downloads: every address and redirect checked, the time limited. */
class FetcherTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val port get() = server.address.port
    private val inside = AtomicInteger()

    init {
        server.createContext("/file") { exchange ->
            val body = "plugin bytes".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/java-archive")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/moved") { exchange ->
            exchange.responseHeaders.add("Location", "/file")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/inward") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/inside")
            exchange.sendResponseHeaders(301, -1)
            exchange.close()
        }
        server.createContext("/inside") { exchange ->
            inside.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.createContext("/loop") { exchange ->
            exchange.responseHeaders.add("Location", "/loop")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/missing") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/slow") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write("a".toByteArray())
            exchange.responseBody.flush()
            Thread.sleep(5_000)
            runCatching { exchange.close() }
        }
    }

    @AfterTest
    fun stop() = server.stop(0)

    /** Lets this test's server through by its name and refuses it by its address, as a private address would be. */
    private val fetcher = Fetcher(check = { url -> if ("://127.0.0.1" in url) "127.0.0.1 is on this machine or a private network" else null })

    private fun local(path: String) = "http://localhost:$port$path"

    private fun failure(block: () -> Unit) = assertFailsWith<ApiException> { block() }

    @Test
    fun `a file downloads after redirects with its type`() {
        fetcher.open(local("/moved"), "WorldAPI/test").use { fetched ->
            assertEquals("plugin bytes", fetched.input.readAllBytes().decodeToString())
            assertEquals("application/java-archive", fetched.contentType)
            assertEquals(12L, fetched.length)
            assertEquals(local("/file"), fetched.url)
        }
    }

    @Test
    fun `a redirect to an inside address is refused before it connects`() {
        val refused = failure { fetcher.open(local("/inward"), "WorldAPI/test") }
        assertEquals("address_refused", refused.code)
        assertContains(refused.message, "127.0.0.1")
        assertEquals(0, inside.get())
    }

    @Test
    fun `this machine and private networks are refused over http and https`() {
        val default = Fetcher()
        for (url in listOf("http://127.0.0.1:8110/api", "http://192.168.1.10/a.jar", "https://127.0.0.1/a.jar", "https://localhost/a.jar", "https://10.0.0.1/a.jar", "https://169.254.169.254/latest", "https://[::1]/a.jar", "ftp://example.com/a.jar")) {
            assertEquals("address_refused", failure { default.open(url, "WorldAPI/test") }.code, url)
        }
    }

    @Test
    fun `endless redirects, failing sources, and slow ones stop`() {
        assertContains(failure { fetcher.open(local("/loop"), "WorldAPI/test") }.message, "redirects more than")
        val missing = failure { fetcher.open(local("/missing"), "WorldAPI/test") }
        assertEquals("fetch_failed", missing.code)
        assertContains(missing.message, "404")
        val slow = failure { fetcher.open(local("/slow"), "WorldAPI/test", Duration.ofSeconds(1)).use { it.input.readAllBytes() } }
        assertEquals("fetch_timeout", slow.code)
    }

    @Test
    fun `the audit log sees an address without its query or password`() {
        assertEquals("https://cdn.modrinth.com/data/a.jar", Fetcher.shown("https://user:secret@cdn.modrinth.com/data/a.jar?token=abc"))
    }

    @Test
    fun `config yml decides on plain http and private addresses`() {
        assertEquals(null, Addresses.refusal("http://1.1.1.1/a.jar", httpsOnly = false))
        assertContains(Addresses.refusal("http://1.1.1.1/a.jar", httpsOnly = true)!!, "https://")
        assertContains(Addresses.refusal("ftp://1.1.1.1/a.jar", httpsOnly = false)!!, "http://")
        assertEquals(null, Addresses.refusal("http://192.168.1.10/a.jar", httpsOnly = false, privateAddresses = true))
        assertContains(Addresses.refusal("http://192.168.1.10/a.jar", httpsOnly = true, privateAddresses = true)!!, "https://")
    }
}
