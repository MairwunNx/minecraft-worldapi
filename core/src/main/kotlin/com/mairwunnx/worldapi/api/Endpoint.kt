package com.mairwunnx.worldapi.api

import com.mairwunnx.worldapi.core.WorldApi
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.io.OutputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/**
 * One REST operation: the route, who may call it, its typed body and response, and the handler.
 * The HTTP server and the OpenAPI document both read this list, so the docs can't drift from
 * the code. [A] is the platform's [WorldApi] the handler needs: an endpoint for any platform takes [WorldApi] itself.
 */
class Endpoint<in A : WorldApi>(
    val method: HttpMethod,
    val path: String,
    val tag: String,
    val summary: String,
    val description: String?,
    val scope: Scope,
    val query: List<QueryParam>,
    val body: KSerializer<*>?,
    /** Null means the operation answers 204 with no body. */
    val response: KSerializer<*>?,
    val status: HttpStatusCode,
    val handler: suspend ApiCall<A>.(Any?) -> Any?,
    /** Permissions that do instead of [scope]; the handler then checks which one fits the request. */
    val orScopes: List<Scope> = emptyList(),
    /** A permission the full answer needs on top, such as players:private for coordinates and items; without it parts are hidden or refused. */
    val also: Scope? = null,
    /** The content types of an answer that isn't JSON: the handler returns a [Download]. */
    val produces: List<String> = emptyList(),
    /** The content type of a body that isn't JSON, such as a file's bytes: the server leaves it unread, and the handler streams it from [ApiCall.call]. */
    val consumes: String? = null,
) {
    val writes get() = method != HttpMethod.Get
    val pathParams: List<String> = Regex("\\{(\\w+)(\\.\\.\\.)?}").findAll(path).map { it.groupValues[1] }.toList()

    /** The path as OpenAPI writes it: a tail parameter `{key...}` becomes `{key}`. */
    val documentedPath get() = path.replace("...}", "}")
}

enum class ParamType(val schema: String) { STRING("string"), INTEGER("integer"), NUMBER("number"), BOOLEAN("boolean") }

class QueryParam(
    val name: String,
    val type: ParamType,
    val description: String,
    val required: Boolean = false,
    val values: List<String>? = null,
    /** The parameter may come more than once, as `?path=a&path=b`; the handler reads it with [ApiCall.queries]. */
    val repeated: Boolean = false,
)

fun string(name: String, description: String, required: Boolean = false, values: List<String>? = null, repeated: Boolean = false) =
    QueryParam(name, ParamType.STRING, description, required, values, repeated)

fun integer(name: String, description: String, required: Boolean = false) = QueryParam(name, ParamType.INTEGER, description, required)
fun number(name: String, description: String, required: Boolean = false) = QueryParam(name, ParamType.NUMBER, description, required)
fun boolean(name: String, description: String) = QueryParam(name, ParamType.BOOLEAN, description)

/** The standard `limit` and `cursor` pair for paginated lists. */
val pageParams = listOf(
    integer("limit", "How many items to return; the server caps it. 0 returns only `total` where a list has one"),
    string("cursor", "The `nextCursor` from the previous page"),
)

/**
 * An answer that isn't JSON: a file, or an archive written as it goes. The handler checks everything before it returns one,
 * since once bytes flow an error can't change the status. [write] runs on an IO thread and may block.
 */
class Download(
    val contentType: ContentType,
    /** The name the client saves it under, sent in `Content-Disposition`. */
    val fileName: String,
    /** `Content-Length`, when known before the first byte. */
    val length: Long?,
    val headers: Map<String, String> = emptyMap(),
    val write: (OutputStream) -> Unit,
)

/** A request without a body. An empty body or `{}` both decode to it. */
@Serializable
class NoBody

/** Collects the endpoints of one resource group, all under one OpenAPI tag. Its GETs need [read] unless they say otherwise. */
class EndpointGroup<A : WorldApi>(val tag: String, val read: Scope) {
    val endpoints = mutableListOf<Endpoint<A>>()

    @PublishedApi
    internal fun add(
        method: HttpMethod, path: String, summary: String, description: String?, scope: Scope,
        query: List<QueryParam>, body: KSerializer<*>?, response: KSerializer<*>?, status: HttpStatusCode,
        orScopes: List<Scope> = emptyList(), also: Scope? = null, produces: List<String> = emptyList(), consumes: String? = null,
        handler: suspend ApiCall<A>.(Any?) -> Any?,
    ) {
        endpoints += Endpoint(method, path, tag, summary, description, scope, query, body, response, status, handler, orScopes, also, produces, consumes)
    }

    /** A PUT whose body is bytes of [consumes], not JSON: the handler reads it as a stream, so it may be larger than http.maxBodyBytes. */
    inline fun <reified R> upload(
        path: String, summary: String, scope: Scope, description: String? = null, query: List<QueryParam> = emptyList(),
        consumes: String = "application/octet-stream", noinline handler: suspend ApiCall<A>.() -> R,
    ) = add(HttpMethod.Put, path, summary, description, scope, query, null, responseOf<R>(), HttpStatusCode.OK, consumes = consumes) { handler() }

    /** A GET that answers with a file or a stream of [produces] content types rather than JSON. */
    fun download(
        path: String, summary: String, description: String? = null, scope: Scope = read,
        query: List<QueryParam> = emptyList(), orScopes: List<Scope> = emptyList(), also: Scope? = null, produces: List<String>,
        handler: suspend ApiCall<A>.() -> Download,
    ) = add(HttpMethod.Get, path, summary, description, scope, query, null, null, HttpStatusCode.OK, orScopes, also, produces) { handler() }

    inline fun <reified R> get(
        path: String, summary: String, description: String? = null, scope: Scope = read,
        query: List<QueryParam> = emptyList(), orScopes: List<Scope> = emptyList(), also: Scope? = null,
        noinline handler: suspend ApiCall<A>.() -> R,
    ) = add(HttpMethod.Get, path, summary, description, scope, query, null, responseOf<R>(), HttpStatusCode.OK, orScopes, also) { handler() }

    inline fun <reified B, reified R> post(
        path: String, summary: String, scope: Scope, description: String? = null, query: List<QueryParam> = emptyList(),
        status: HttpStatusCode = HttpStatusCode.OK, orScopes: List<Scope> = emptyList(), noinline handler: suspend ApiCall<A>.(B) -> R,
    ) = add(HttpMethod.Post, path, summary, description, scope, query, serializer<B>(), responseOf<R>(), status, orScopes) {
        @Suppress("UNCHECKED_CAST") handler(it as B)
    }

    inline fun <reified B, reified R> put(
        path: String, summary: String, scope: Scope, description: String? = null, noinline handler: suspend ApiCall<A>.(B) -> R,
    ) = add(HttpMethod.Put, path, summary, description, scope, emptyList(), serializer<B>(), responseOf<R>(), HttpStatusCode.OK) {
        @Suppress("UNCHECKED_CAST") handler(it as B)
    }

    inline fun <reified B, reified R> patch(
        path: String, summary: String, scope: Scope, description: String? = null, noinline handler: suspend ApiCall<A>.(B) -> R,
    ) = add(HttpMethod.Patch, path, summary, description, scope, emptyList(), serializer<B>(), responseOf<R>(), HttpStatusCode.OK) {
        @Suppress("UNCHECKED_CAST") handler(it as B)
    }

    inline fun <reified R> delete(
        path: String, summary: String, scope: Scope, description: String? = null, query: List<QueryParam> = emptyList(),
        orScopes: List<Scope> = emptyList(), noinline handler: suspend ApiCall<A>.() -> R,
    ) = add(HttpMethod.Delete, path, summary, description, scope, query, null, responseOf<R>(), HttpStatusCode.OK, orScopes) { handler() }

    @PublishedApi
    internal inline fun <reified R> responseOf(): KSerializer<*>? = if (R::class == Unit::class) null else serializer<R>()
}

/** Endpoints for every platform: their handlers see only what [WorldApi] holds. */
fun endpoints(tag: String, read: Scope, block: EndpointGroup<WorldApi>.() -> Unit): List<Endpoint<WorldApi>> = endpointsOf(tag, read, block)

/** Endpoints whose handlers need a platform's own [WorldApi]; each platform names its type in its own `endpoints`. */
fun <A : WorldApi> endpointsOf(tag: String, read: Scope, block: EndpointGroup<A>.() -> Unit): List<Endpoint<A>> = EndpointGroup<A>(tag, read).apply(block).endpoints
