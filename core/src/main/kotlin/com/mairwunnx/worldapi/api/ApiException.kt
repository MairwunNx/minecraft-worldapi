package com.mairwunnx.worldapi.api

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

/** Thrown anywhere in a handler; the HTTP layer turns it into `{ "error": { code, message } }`, with [syntax] when a file doesn't parse and [edit] when an edit doesn't match. */
class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
    val syntax: SyntaxError? = null,
    val edit: EditProblem? = null,
) : RuntimeException(message)

@Serializable
data class ErrorBody(val error: ErrorDetail)

@Serializable
data class ErrorDetail(
    val code: String,
    val message: String,
    /** With `invalid_syntax`: where the text a write would leave doesn't parse. */
    val syntax: SyntaxError? = null,
    /** With `edit_not_found` and `edit_not_unique`: which edit missed, and where to look. */
    val edit: EditProblem? = null,
)

/** Why an edit of POST /files/edit didn't match. */
@Serializable
data class EditProblem(
    /** The edit's index in `edits`, from 0. None of the edits was applied. */
    val index: Int,
    /**
     * With `edit_not_found`, what differs from the closest text: `line_endings`, `indentation`, `tabs`, `trailing_spaces`, `quotes`, `spaces`
     * (inside a line), `line_breaks` (lines joined, split, or blank lines), `text` (the words differ), or `nothing_similar`. `line_numbers` comes first
     * when WorldAPI left out the line numbers oldText was copied with.
     */
    val reasons: List<String> = emptyList(),
    /** With `edit_not_found`, from 1: the first and last line of the closest text; absent with `nothing_similar`. */
    val line: Int? = null,
    val endLine: Int? = null,
    /** With `edit_not_found`: the closest text and two lines around it, numbered as /files/read shows them. Copy oldText from it without the numbers. */
    val closest: String? = null,
    /** With `edit_not_unique`: the line each match starts on, the first 20. */
    val lines: List<Int> = emptyList(),
    /** With `edit_not_unique`: how many times oldText appears. */
    val count: Int? = null,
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
