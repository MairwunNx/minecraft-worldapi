package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.webhooks.Addresses
import io.ktor.http.HttpStatusCode
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Downloads a file for POST /files/fetch. Every address, the first and each redirect's, passes [check] before WorldAPI
 * connects: [Addresses.refusal] by config.yml's files.fetch, which by default takes http and https but nothing on this
 * machine or a private network.
 * The whole download, redirects included, has a time limit; past it the stream closes.
 */
class Fetcher(private val check: (String) -> String? = { Addresses.refusal(it, httpsOnly = false) }, private val client: HttpClient = shared) {
    /** An answer whose body is still to read: close it, or read it to the end. */
    class Fetched(val input: InputStream, val length: Long?, val contentType: String?, val url: String) : AutoCloseable {
        override fun close() = input.close()
    }

    fun open(url: String, userAgent: String, timeout: Duration = TIMEOUT): Fetched {
        val deadline = System.nanoTime() + timeout.toNanos()
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            check(current)?.let { throw ApiException(HttpStatusCode.BadRequest, "address_refused", "WorldAPI won't fetch ${shown(current)}: $it") }
            val left = Duration.ofNanos(deadline - System.nanoTime())
            if (left.isNegative || left.isZero) timedOut(timeout)
            val request = try {
                HttpRequest.newBuilder(URI.create(current)).timeout(left).header("User-Agent", userAgent).GET().build()
            } catch (_: IllegalArgumentException) {
                throw ApiException(HttpStatusCode.BadRequest, "invalid_url", "${shown(current)} isn't a URL WorldAPI can fetch")
            }
            val response = try {
                client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            } catch (_: HttpConnectTimeoutException) {
                throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "${shown(current)} didn't accept a connection within ${CONNECT.toSeconds()} seconds")
            } catch (_: HttpTimeoutException) {
                timedOut(timeout)
            } catch (error: IOException) {
                throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "${shown(current)} didn't answer: ${error.message ?: error.javaClass.simpleName}")
            }
            val status = response.statusCode()
            val location = response.headers().firstValue("Location").orElse(null)
            if (status in 300..399 && location != null) {
                response.body().close()
                current = runCatching { URI.create(current).resolve(location.trim()).toString() }
                    .getOrElse { throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "${shown(current)} redirects to an address that isn't a URL") }
                return@repeat
            }
            if (status !in 200..299) {
                response.body().close()
                throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "${shown(current)} answered $status")
            }
            val length = response.headers().firstValueAsLong("Content-Length").takeIf { it.isPresent }?.asLong
            val input = Deadline(response.body(), deadline, timeout)
            // A read that hangs never sees the deadline: closing the stream ends it.
            CompletableFuture.delayedExecutor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS).execute { input.expire() }
            return Fetched(input, length, response.headers().firstValue("Content-Type").orElse(null), current)
        }
        throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "${shown(url)} redirects more than $MAX_REDIRECTS times")
    }

    /** A body that stops at the deadline, with 504 fetch_timeout. */
    private class Deadline(private val source: InputStream, private val deadline: Long, private val timeout: Duration) : FilterInputStream(source) {
        @Volatile private var expired = false

        fun expire() {
            expired = true
            runCatching { source.close() }
        }

        private fun <T> timed(block: () -> T): T {
            if (expired || System.nanoTime() > deadline) timedOut(timeout)
            return try {
                block()
            } catch (error: IOException) {
                if (expired) timedOut(timeout)
                throw ApiException(HttpStatusCode.BadGateway, "fetch_failed", "The download broke off: ${error.message ?: error.javaClass.simpleName}")
            }
        }

        override fun read(): Int = timed { super.read() }
        override fun read(b: ByteArray, off: Int, len: Int): Int = timed { super.read(b, off, len) }
    }

    companion object {
        const val MAX_REDIRECTS = 5

        /** How long one fetch may take, redirects and the body included. */
        val TIMEOUT: Duration = Duration.ofMinutes(5)

        /** How long WorldAPI waits for a source to accept a connection. */
        private val CONNECT: Duration = Duration.ofSeconds(10)

        private val shared: HttpClient by lazy {
            HttpClient.newBuilder().connectTimeout(CONNECT).followRedirects(HttpClient.Redirect.NEVER).build()
        }

        private fun timedOut(timeout: Duration): Nothing =
            throw ApiException(HttpStatusCode.GatewayTimeout, "fetch_timeout", "The download took longer than ${timeout.toSeconds()} seconds")

        /** A URL as the audit log and errors show it: no user name or password, no query, which may carry a key. */
        fun shown(url: String): String = runCatching {
            val uri = URI.create(url)
            if (uri.scheme == null || uri.host == null) return url.substringBefore('?').take(200)
            URI(uri.scheme, null, uri.host, uri.port, uri.path, null, null).toString()
        }.getOrElse { url.substringBefore('?').take(200) }
    }
}
