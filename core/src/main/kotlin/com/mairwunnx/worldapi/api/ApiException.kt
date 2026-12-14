package com.mairwunnx.worldapi.api

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

/** Thrown anywhere in a handler; the HTTP layer turns it into `{ "error": { code, message } }`, with [syntax] when a file doesn't parse. */
class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
    val syntax: SyntaxError? = null,
) : RuntimeException(message)

@Serializable
data class ErrorBody(val error: ErrorDetail)

@Serializable
data class ErrorDetail(
    val code: String,
    val message: String,
    /** With `invalid_syntax`: where the text a write would leave doesn't parse. */
    val syntax: SyntaxError? = null,
)

/** Where a config doesn't parse, as its format's parser reports it. */
@Serializable
data class SyntaxError(
    /** `yaml`, `json`, `hocon`, `toml`, or `properties`. */
    val format: String,
    /** From 1, in the text the write would leave. */
    val line: Int,
    /** From 1; absent for HOCON, whose parser names only the line. */
    val column: Int? = null,
    /** The parser's own words. */
    val message: String,
    /** The line and three on each side, numbered as /files/read shows them. */
    val context: String,
)

fun badRequest(message: String, code: String = "invalid_request"): Nothing =
    throw ApiException(HttpStatusCode.BadRequest, code, message)

fun notFound(code: String, message: String): Nothing = throw ApiException(HttpStatusCode.NotFound, code, message)

fun conflict(code: String, message: String): Nothing = throw ApiException(HttpStatusCode.Conflict, code, message)

fun <T : Any> T?.orNotFound(code: String, message: () -> String): T = this ?: notFound(code, message())
