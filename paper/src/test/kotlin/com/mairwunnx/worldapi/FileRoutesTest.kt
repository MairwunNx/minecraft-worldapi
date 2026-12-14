package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.HttpServer
import com.mairwunnx.worldapi.config.Auth
import com.mairwunnx.worldapi.config.FetchSettings
import com.mairwunnx.worldapi.config.FileSettings
import com.mairwunnx.worldapi.config.Token
import com.mairwunnx.worldapi.config.WorldApiConfig
import com.mairwunnx.worldapi.files.Fetcher
import com.mairwunnx.worldapi.routes.fileRoutes
import com.mairwunnx.worldapi.stats.Nbt
import com.mairwunnx.worldapi.stats.NbtList
import com.mairwunnx.worldapi.ws.WebSocketHub
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.sun.net.httpserver.HttpServer as LocalServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.logging.Logger
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** /files over HTTP: any file reads, programs need host:execute, and files.hidden hides. */
class FileRoutesTest {
    private val writer = "writer-token-0123456789"
    private val owner = "owner-token-0123456789"
    private val reader = "reader-token-0123456789"
    private val logger = "logger-token-0123456789"
    private val watcher = "watcher-token-0123456789"
    private val config = WorldApiConfig(
        auth = Auth(
            tokens = listOf(
                Token("writer", writer, listOf("files:read", "files:write")),
                Token("owner", owner, listOf("owner")),
                Token("reader", reader, listOf("files:read")),
                Token("logger", logger, listOf("logs:read")),
                Token("watcher", watcher, listOf("files:read", "players:private")),
            ),
        ),
        files = FileSettings(hidden = listOf("*.secret", "plugins/Private/**")),
    )

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject
    private fun code(body: String) = json(body)["error"]!!.jsonObject["code"]!!.jsonPrimitive.content

    private fun test(config: WorldApiConfig = this.config, block: suspend ApplicationTestBuilder.(TestApi) -> Unit) = TestApi(config).use { fake ->
        val hub = WebSocketHub(fake.ref::get, { null }) { _, _ -> emptyList() }
        testApplication {
            application { HttpServer(fake.api, fileRoutes, hub, Logger.getAnonymousLogger()).configure(this) }
            block(fake)
        }
    }

    private suspend fun ApplicationTestBuilder.write(token: String, path: String, content: String) = client.put("/api/v1/files/write") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(JsonObject(mapOf("path" to kotlinx.serialization.json.JsonPrimitive(path), "content" to kotlinx.serialization.json.JsonPrimitive(content))).toString())
    }

    @Test
    fun `programs need host execute on top of files write`() = test { fake ->
        fake.root.resolve("plugins").createDirectories()
        for (path in listOf("plugins/New.jar", "start.sh", "run.BAT", "lib.so")) {
            val refused = write(writer, path, "x")
            assertEquals(HttpStatusCode.Forbidden, refused.status, path)
            assertEquals("missing_scope", code(refused.bodyAsText()), path)
            assertContains(refused.bodyAsText(), "host:execute")
            assertFalse(Files.exists(fake.root.resolve(path)), path)
            assertEquals(HttpStatusCode.OK, write(owner, path, "x").status, path)
        }
        // Any other text goes with files:write alone, whatever its extension.
        assertEquals(HttpStatusCode.OK, write(writer, "notes.anything", "hello").status)
        assertEquals(HttpStatusCode.OK, write(writer, ".env", "KEY=1").status)
        assertEquals("hello", fake.root.resolve("notes.anything").readText())
    }

    @Test
    fun `a text file of any kind reads, a binary one says how to get it`() = test { fake ->
        fake.root.resolve(".env").writeText("KEY=1")
        fake.root.resolve("plugins/Some").createDirectories().resolve("data.db").writeText("not really a database")
        val env = client.get("/api/v1/files/read") { bearerAuth(reader); parameter("path", ".env") }
        assertEquals(HttpStatusCode.OK, env.status)
        assertContains(json(env.bodyAsText())["content"]!!.jsonPrimitive.content, "KEY=1")
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/files/read") { bearerAuth(reader); parameter("path", "plugins/Some/data.db") }.status)
        Files.write(fake.root.resolve("server.jar"), byteArrayOf(0x50, 0x4b, 3, 4, 0, 0, 1, 2))
        val binary = client.get("/api/v1/files/read") { bearerAuth(reader); parameter("path", "server.jar") }
        assertEquals(HttpStatusCode.BadRequest, binary.status)
        assertEquals("binary_file", code(binary.bodyAsText()))
        assertContains(binary.bodyAsText(), "8 bytes")
        assertContains(binary.bodyAsText(), "/files/download")
    }

    @Test
    fun `a world's player files need players private, and NBT reads as SNBT`() = test { fake ->
        val world = fake.root.resolve("world/playerdata").createDirectories().parent
        Files.write(world.resolve("level.dat"), Nbt.gzip(linkedMapOf("Data" to linkedMapOf<String, Any>("LevelName" to "world"))))
        val player = Nbt.gzip(linkedMapOf("Pos" to NbtList(6, listOf(1.0, 64.0, 2.0)), "Inventory" to NbtList(Nbt.COMPOUND, listOf(linkedMapOf<String, Any>("id" to "minecraft:diamond")))))
        Files.write(world.resolve("playerdata/u.dat"), player)
        world.resolve("stats").createDirectories().resolve("u.json").writeText("{\"stats\": {}}")
        suspend fun read(token: String, path: String, vararg query: Pair<String, Any>) = client.get("/api/v1/files/read") {
            bearerAuth(token); parameter("path", path); query.forEach { (key, value) -> parameter(key, value) }
        }
        val level = json(read(reader, "world/level.dat").bodyAsText())
        assertEquals("snbt", level["format"]!!.jsonPrimitive.content)
        assertEquals("false", level["writable"]!!.jsonPrimitive.content)
        assertContains(level["content"]!!.jsonPrimitive.content, "Data: {LevelName: \"world\"}")
        for (path in listOf("world/playerdata/u.dat", "world/stats/u.json", "world/playerdata")) {
            val refused = read(reader, path)
            assertEquals(HttpStatusCode.Forbidden, refused.status, path)
            assertContains(refused.bodyAsText(), "players:private")
        }
        assertEquals(HttpStatusCode.Forbidden, list(reader, "path" to "world/playerdata").status)
        val grep = json(read(watcher, "world/playerdata/u.dat", "grep" to "diamond").bodyAsText())
        assertEquals("snbt", grep["format"]!!.jsonPrimitive.content)
        assertEquals(1, grep["matches"]!!.jsonPrimitive.content.toInt())
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(player)), grep["sha256"]!!.jsonPrimitive.content)
        // The folder shows, closed; walks, searches, and zips leave what's in it out.
        val listed = json(list(reader, "path" to "world", "depth" to 3).bodyAsText())["entries"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content }
        assertEquals(listOf("world/playerdata", "world/stats", "world/level.dat"), listed)
        val found = client.get("/api/v1/files/search") { bearerAuth(reader); parameter("path", "world"); parameter("name", "*.*") }.bodyAsText()
        assertFalse("u.dat" in found || "u.json" in found, found)
        val zip = client.get("/api/v1/files/download") { bearerAuth(reader); parameter("path", "world") }.bodyAsBytes()
        assertEquals(listOf("world/", "world/level.dat"), names(zip))
        val full = client.get("/api/v1/files/download") { bearerAuth(watcher); parameter("path", "world") }.bodyAsBytes()
        assertTrue("world/playerdata/u.dat" in names(full))
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/files/download") { bearerAuth(reader); parameter("path", "world/playerdata/u.dat") }.status)
    }

    private fun names(zip: ByteArray) = ZipInputStream(ByteArrayInputStream(zip)).use { input -> generateSequence { input.nextEntry?.name }.toList() }

    @Test
    fun `a reader without host execute sees programs as read only`() = test { fake ->
        fake.root.resolve("start.sh").writeText("#!/bin/sh\necho hi\n")
        val read = json(client.get("/api/v1/files/read") { bearerAuth(writer); parameter("path", "start.sh") }.bodyAsText())
        assertEquals("false", read["writable"]!!.jsonPrimitive.content)
        assertEquals("Writing programs needs host:execute", read["readOnlyReason"]!!.jsonPrimitive.content)
        val mine = json(client.get("/api/v1/files/read") { bearerAuth(owner); parameter("path", "start.sh") }.bodyAsText())
        assertEquals("true", mine["writable"]!!.jsonPrimitive.content)
    }

    @Test
    fun `hidden paths, WorldAPI's folder, and backups stay closed`() = test { fake ->
        fake.root.resolve("plugins/Private").createDirectories().resolve("config.yml").writeText("a: 1")
        fake.root.resolve("plugins/Public").createDirectories().resolve("key.secret").writeText("x")
        fake.own.resolve("config.yml").writeText("tokens: []")
        fake.own.resolve("backups").createDirectories()
        for (path in listOf("plugins/Private/config.yml", "plugins/Private", "plugins/Public/key.secret", "plugins/WorldAPI/config.yml", "plugins/WorldAPI/backups")) {
            val read = client.get("/api/v1/files/read") { bearerAuth(owner); parameter("path", path) }
            assertEquals(HttpStatusCode.Forbidden, read.status, path)
        }
        assertEquals(HttpStatusCode.Forbidden, write(owner, "plugins/Private/new.yml", "a: 1").status)
        assertEquals(HttpStatusCode.Forbidden, write(owner, "plugins/Public/new.secret", "x").status)
        val names = json(client.get("/api/v1/files") { bearerAuth(owner); parameter("path", "plugins") }.bodyAsText())["entries"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("Public"), names)
        val inside = json(client.get("/api/v1/files") { bearerAuth(owner); parameter("path", "plugins/Public") }.bodyAsText())["entries"]!!.jsonArray
        assertTrue(inside.isEmpty())
    }

    @Test
    fun `logs need logs read, and nobody writes them`() = test { fake ->
        fake.root.resolve("logs").createDirectories().resolve("latest.log").writeText("hello")
        val read = client.get("/api/v1/files/read") { bearerAuth(reader); parameter("path", "logs/latest.log") }
        assertEquals(HttpStatusCode.Forbidden, read.status)
        assertEquals("missing_scope", code(read.bodyAsText()))
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/files/read") { bearerAuth(owner); parameter("path", "logs/latest.log") }.status)
        assertEquals(HttpStatusCode.Forbidden, write(owner, "logs/latest.log", "bye").status)
        assertEquals(HttpStatusCode.Forbidden, write(owner, "logs/new.txt", "bye").status)
        assertEquals("hello", fake.root.resolve("logs/latest.log").readText())
    }

    private suspend fun ApplicationTestBuilder.list(token: String, vararg query: Pair<String, Any>) = client.get("/api/v1/files") {
        bearerAuth(token)
        query.forEach { (key, value) -> parameter(key, value) }
    }

    @Test
    fun `a tree lists in pages and opens logs only with logs read`() = test { fake ->
        for (path in listOf("logs/latest.log", "plugins/TAB/config.yml", "plugins/TAB/groups.yml", "plugins/Private/key.yml", "server.properties")) {
            fake.root.resolve(path).parent.createDirectories()
            fake.root.resolve(path).writeText("x")
        }
        val whole = json(list(reader, "depth" to 3).bodyAsText())
        val paths = whole["entries"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content }
        assertEquals(listOf("logs", "plugins", "plugins/TAB", "plugins/TAB/config.yml", "plugins/TAB/groups.yml", "server.properties"), paths)
        assertEquals("2", whole["entries"]!!.jsonArray[2].jsonObject["depth"]!!.jsonPrimitive.content)
        assertTrue(json(list(owner, "depth" to 2).bodyAsText())["entries"]!!.jsonArray.any { it.jsonObject["path"]!!.jsonPrimitive.content == "logs/latest.log" })
        val seen = mutableListOf<String>()
        var cursor: String? = null
        do {
            val page = json(list(reader, "depth" to 3, "limit" to 2, *listOfNotNull(cursor?.let { "cursor" to it }).toTypedArray()).bodyAsText())
            seen += page["entries"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content }
            cursor = page["nextCursor"]?.jsonPrimitive?.content
            assertEquals(cursor != null, page["truncated"]!!.jsonPrimitive.content.toBoolean())
        } while (cursor != null)
        assertEquals(paths, seen)
        val yml = json(list(reader, "depth" to 5, "pattern" to "*.{yml,log}").bodyAsText())["entries"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content }
        assertEquals(listOf("plugins", "plugins/TAB", "plugins/TAB/config.yml", "plugins/TAB/groups.yml"), yml)
        for (bad in listOf("depth" to 6, "limit" to 0, "collapseAt" to 0, "cursor" to "%%%")) assertEquals(HttpStatusCode.BadRequest, list(reader, bad).status, bad.first)
    }

    @Test
    fun `a search shows each client what it may read`() = test { fake ->
        fake.root.resolve("server.properties").writeText("motd=Hi\nspawn-radius=10\n")
        fake.root.resolve("logs").createDirectories().resolve("latest.log").writeText("spawn-radius changed\n")
        fake.root.resolve("plugins/Private").createDirectories().resolve("config.yml").writeText("spawn_radius: 1\n")
        fake.own.resolve("config.yml").writeText("spawn-radius: secret")
        suspend fun search(token: String, vararg query: Pair<String, String>) = client.get("/api/v1/files/search") {
            bearerAuth(token)
            query.forEach { (key, value) -> parameter(key, value) }
        }
        fun paths(body: String) = json(body)["files"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content }
        val grep = arrayOf("grep" to "spawn-radius|spawn_radius", "regex" to "true")
        val read = search(reader, *grep)
        assertEquals(HttpStatusCode.OK, read.status)
        assertEquals(listOf("server.properties"), paths(read.bodyAsText()))
        val line = json(read.bodyAsText())["files"]!!.jsonArray.single().jsonObject["lines"]!!.jsonArray.single().jsonObject
        assertEquals(2, line["line"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf("logs/latest.log"), paths(search(logger, *grep).bodyAsText()))
        assertEquals(listOf("logs/latest.log", "server.properties"), paths(search(owner, *grep).bodyAsText()))
        assertEquals(HttpStatusCode.Forbidden, search(reader, "path" to "logs", "grep" to "spawn").status)
        assertEquals(HttpStatusCode.Forbidden, search(logger, "path" to "plugins", "grep" to "spawn").status)
        assertEquals(HttpStatusCode.Forbidden, search(owner, "path" to "plugins/WorldAPI", "grep" to "spawn").status)
        val named = json(search(reader, "name" to "*.properties").bodyAsText())["files"]!!.jsonArray.single().jsonObject
        assertEquals("server.properties", named["path"]!!.jsonPrimitive.content)
        assertTrue("size" in named && "modified" in named && "lines" !in named)
        val counted = json(search(owner, "grep" to "spawn", "filesOnly" to "true").bodyAsText())["files"]!!.jsonArray
        assertEquals(listOf(1, 1), counted.map { it.jsonObject["matches"]!!.jsonPrimitive.content.toInt() })
        assertEquals(HttpStatusCode.BadRequest, search(owner, "grep" to "(", "regex" to "true").status)
        assertEquals(HttpStatusCode.BadRequest, search(owner, "grep" to "x", "context" to "6").status)
    }

    private suspend fun ApplicationTestBuilder.send(token: String, method: String, endpoint: String, body: String) = when (method) {
        "PUT" -> client.put("/api/v1/files/$endpoint") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(body) }
        else -> client.post("/api/v1/files/$endpoint") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(body) }
    }

    private fun sha256(text: String) = com.mairwunnx.worldapi.files.ServerFiles.sha256(text.toByteArray())

    @Test
    fun `a config that wouldn't parse is refused with where and why, unless forced or broken before`() = test { fake ->
        val config = fake.root.resolve("plugins/Some").createDirectories().resolve("config.yml")
        config.writeText("settings:\n  a: 1\n  b: 2\n")

        val refused = send(writer, "POST", "edit", """{"path":"plugins/Some/config.yml","edits":[{"oldText":"  b: 2","newText":"\tb: 2"}]}""")
        assertEquals(HttpStatusCode.BadRequest, refused.status, refused.bodyAsText())
        val error = json(refused.bodyAsText())["error"]!!.jsonObject
        assertEquals("invalid_syntax", error["code"]!!.jsonPrimitive.content)
        val syntax = error["syntax"]!!.jsonObject
        assertEquals("yaml", syntax["format"]!!.jsonPrimitive.content)
        assertEquals(3, syntax["line"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, syntax["column"]!!.jsonPrimitive.content.toInt())
        assertEquals("1\tsettings:\n2\t  a: 1\n3\t\tb: 2\n", syntax["context"]!!.jsonPrimitive.content)
        assertEquals("settings:\n  a: 1\n  b: 2\n", config.readText())
        // A dry run refuses it the same way, and a JSON list file too.
        assertEquals(HttpStatusCode.BadRequest, send(writer, "PUT", "write", """{"path":"plugins/Some/config.yml","content":"a: 1\na: 2\n","dryRun":true}""").status)
        val list = send(owner, "PUT", "write", """{"path":"ops.json","content":"[\n  {\"name\": \"a\",}\n]\n"}""")
        assertEquals("invalid_syntax", code(list.bodyAsText()))
        assertFalse(Files.exists(fake.root.resolve("ops.json")))

        // force writes it and says so.
        val forced = send(writer, "PUT", "write", """{"path":"plugins/Some/config.yml","content":"a: \"open\n","force":true}""")
        assertEquals(HttpStatusCode.OK, forced.status, forced.bodyAsText())
        val forcedAnswer = json(forced.bodyAsText())
        assertEquals("yaml", forcedAnswer["checkedAs"]!!.jsonPrimitive.content)
        assertContains(forcedAnswer["warnings"]!!.jsonArray.single().jsonPrimitive.content, "written anyway because of force")
        assertEquals("a: \"open\n", config.readText())

        // The file is broken now, so a step that doesn't fix it yet goes through with a warning, and the step that does goes through clean.
        val step = json(send(writer, "PUT", "write", """{"path":"plugins/Some/config.yml","content":"a: \"open\nb: 1\n"}""").bodyAsText())
        assertContains(step["warnings"]!!.jsonArray.single().jsonPrimitive.content, "already invalid before this change at line")
        val fixed = json(send(writer, "POST", "edit", """{"path":"plugins/Some/config.yml","edits":[{"oldText":"a: \"open","newText":"a: \"closed\""}]}""").bodyAsText())
        assertEquals(0, fixed["warnings"]!!.jsonArray.size)
        assertEquals("a: \"closed\"\nb: 1\n", config.readText())

        // Files WorldAPI doesn't parse go as they are.
        val text = json(send(writer, "PUT", "write", """{"path":"notes.txt","content":"a: \"open\n"}""").bodyAsText())
        assertFalse("checkedAs" in text)
    }

    @Test
    fun `an edit that misses answers with the closest lines and why, and numbered oldText still matches`() = test { fake ->
        fake.root.resolve("server.properties").writeText("motd=Old\n  pvp=true\n")
        val missed = send(writer, "POST", "edit", """{"path":"server.properties","edits":[{"oldText":"motd=Old\n    pvp=true","newText":"motd=Old\n  pvp=false"}]}""")
        assertEquals(HttpStatusCode.BadRequest, missed.status)
        val error = json(missed.bodyAsText())["error"]!!.jsonObject
        assertEquals("edit_not_found", error["code"]!!.jsonPrimitive.content)
        val edit = error["edit"]!!.jsonObject
        assertEquals(listOf("indentation"), edit["reasons"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("1\tmotd=Old\n2\t  pvp=true\n", edit["closest"]!!.jsonPrimitive.content)
        assertEquals("1", edit["line"]!!.jsonPrimitive.content)

        val numbered = send(writer, "POST", "edit", """{"path":"server.properties","edits":[{"oldText":"2\t  pvp=true","newText":"2\t  pvp=false"}]}""")
        assertEquals(HttpStatusCode.OK, numbered.status, numbered.bodyAsText())
        assertContains(json(numbered.bodyAsText())["warnings"]!!.jsonArray.single().jsonPrimitive.content, "line numbers")
        assertEquals("motd=Old\n  pvp=false\n", fake.root.resolve("server.properties").readText())
    }

    @Test
    fun `a dry run checks everything, answers with the diff, and writes nothing`() = test { fake ->
        val properties = fake.root.resolve("server.properties")
        properties.writeText("motd=Old\npvp=true\n")
        val sha = sha256("motd=Old\npvp=true\n")
        val backups = fake.own.resolve("backups")
        fun backupCount() = if (Files.isDirectory(backups)) Files.walk(backups).use { stream -> stream.filter(Files::isRegularFile).count() } else 0L

        val dry = send(writer, "PUT", "write", """{"path":"server.properties","content":"motd=New\npvp=true\n","expectedSha256":"$sha","dryRun":true}""")
        assertEquals(HttpStatusCode.OK, dry.status, dry.bodyAsText())
        val answer = json(dry.bodyAsText())
        assertEquals("true", answer["dryRun"]!!.jsonPrimitive.content)
        assertEquals("--- a/server.properties\n+++ b/server.properties\n@@ -1,2 +1,2 @@\n-motd=Old\n+motd=New\n pvp=true\n", answer["diff"]!!.jsonPrimitive.content)
        assertEquals(sha256("motd=New\npvp=true\n"), answer["sha256"]!!.jsonPrimitive.content)
        assertEquals(1 to 1, answer["added"]!!.jsonPrimitive.content.toInt() to answer["removed"]!!.jsonPrimitive.content.toInt())
        assertFalse("backup" in answer)

        val edit = json(send(writer, "POST", "edit", """{"path":"server.properties","edits":[{"oldText":"pvp=true","newText":"pvp=false"}],"dryRun":true}""").bodyAsText())
        assertContains(edit["diff"]!!.jsonPrimitive.content, "-pvp=true\n+pvp=false\n")
        val set = json(send(writer, "POST", "set", """{"path":"server.properties","values":{"motd":"Set"},"dryRun":true}""").bodyAsText())
        assertContains(set["diff"]!!.jsonPrimitive.content, "-motd=Old\n+motd=Set\n")
        // An edit that doesn't match fails the same way a real one does.
        assertEquals(HttpStatusCode.BadRequest, send(writer, "POST", "edit", """{"path":"server.properties","edits":[{"oldText":"nope","newText":"x"}],"dryRun":true}""").status)

        val created = json(send(writer, "PUT", "write", """{"path":"new.txt","content":"hello\n","dryRun":true}""").bodyAsText())
        assertEquals("true", created["created"]!!.jsonPrimitive.content)
        assertEquals("--- /dev/null\n+++ b/new.txt\n@@ -0,0 +1,1 @@\n+hello\n", created["diff"]!!.jsonPrimitive.content)
        assertFalse(Files.exists(fake.root.resolve("new.txt")))

        // ops.json goes through the server, but a dry run applies nothing and still needs server:console.
        fake.root.resolve("ops.json").writeText("[]")
        assertEquals(HttpStatusCode.Forbidden, send(writer, "PUT", "write", """{"path":"ops.json","content":"[1]","dryRun":true}""").status)
        val ops = json(send(owner, "PUT", "write", """{"path":"ops.json","content":"[\n]\n","dryRun":true}""").bodyAsText())
        assertEquals("true", ops["dryRun"]!!.jsonPrimitive.content)
        assertContains(ops["diff"]!!.jsonPrimitive.content, "+]\n")
        assertEquals("[]", fake.root.resolve("ops.json").readText())

        assertEquals("motd=Old\npvp=true\n", properties.readText())
        assertEquals(0L, backupCount())

        // A stale sha256 answers 409, as a real write does.
        val stale = send(writer, "PUT", "write", """{"path":"server.properties","content":"x","expectedSha256":"0000000000000000000000000000000000000000000000000000000000000000","dryRun":true}""")
        assertEquals(HttpStatusCode.Conflict, stale.status)
        assertEquals("file_changed", code(stale.bodyAsText()))

        val real = json(send(writer, "PUT", "write", """{"path":"server.properties","content":"motd=New\npvp=true\n","expectedSha256":"$sha"}""").bodyAsText())
        assertEquals("false", real["dryRun"]?.jsonPrimitive?.content ?: "false")
        assertContains(real["diff"]!!.jsonPrimitive.content, "-motd=Old\n+motd=New\n")
        assertEquals("motd=New\npvp=true\n", properties.readText())
        assertEquals(1L, backupCount())

        // Successful dry runs leave no audit entry; the refused ones and the real write do.
        val audit = fake.history.auditLog(null, 50, null).map { it.entry.status to it.entry.detail }.reversed()
        assertEquals(listOf(400 to "dry run", 403 to "dry run of write", 409 to "dry run of write", 200 to "write: +1 -1 lines"), audit)
    }

    @Test
    fun `a write says how it takes effect, a dry run too, and leaves it out where no rule knows the file`() = test { fake ->
        fake.root.resolve("server.properties").writeText("motd=Old\n")
        val properties = json(send(writer, "POST", "set", """{"path":"server.properties","values":{"motd":"New"}}""").bodyAsText())
        assertEquals("restart", properties["apply"]!!.jsonObject["how"]!!.jsonPrimitive.content)
        assertEquals("Saved.", properties["note"]!!.jsonPrimitive.content)

        fake.root.resolve("world").createDirectories().resolve("level.dat").writeText("")
        fake.root.resolve("world/datapacks/mine").createDirectories()
        val pack = """{"path":"world/datapacks/mine/pack.mcmeta","content":"{}","dryRun":true}"""
        val packed = send(writer, "PUT", "write", pack).bodyAsText()
        val apply = json(packed)["apply"]?.jsonObject ?: error(packed)
        assertEquals("command" to "minecraft:reload", apply["how"]!!.jsonPrimitive.content to apply["command"]!!.jsonPrimitive.content)

        val notes = json(send(writer, "PUT", "write", """{"path":"notes.txt","content":"hi"}""").bodyAsText())
        assertFalse("apply" in notes)
        assertEquals(fake.api.configNote, notes["note"]!!.jsonPrimitive.content)
    }

    private suspend fun ApplicationTestBuilder.operations(token: String, vararg operations: String) =
        send(token, "POST", "operations", """{"operations":[${operations.joinToString(",")}]}""")

    @Test
    fun `operations run in order, stop at the first failure, and leave a line each in the audit log`() = test { fake ->
        fake.root.resolve("plugins/Foo").createDirectories().resolve("config.yml").writeText("a: 1\n")
        val response = operations(
            writer,
            """{"op":"mkdir","path":"plugins/Foo/old"}""",
            """{"op":"move","path":"plugins/Foo/config.yml","to":"plugins/Foo/old/config.yml"}""",
            """{"op":"copy","path":"plugins/Foo/old","to":"plugins/Foo/copy"}""",
            """{"op":"delete","path":"plugins/Foo/missing.yml"}""",
            """{"op":"delete","path":"plugins/Foo/old","recursive":true}""",
        )
        assertEquals(HttpStatusCode.OK, response.status)
        val body = json(response.bodyAsText())
        assertEquals(listOf("mkdir", "move", "copy"), body["ran"]!!.jsonArray.map { it.jsonObject["op"]!!.jsonPrimitive.content })
        val failed = body["failed"]!!.jsonObject
        assertEquals("404", failed["status"]!!.jsonPrimitive.content)
        assertEquals("file_not_found", failed["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        assertEquals(listOf("plugins/Foo/old"), body["notRun"]!!.jsonArray.map { it.jsonObject["path"]!!.jsonPrimitive.content })
        assertTrue(Files.exists(fake.root.resolve("plugins/Foo/old/config.yml")))
        assertEquals("a: 1\n", fake.root.resolve("plugins/Foo/copy/config.yml").readText())

        val audit = fake.history.auditLog(null, 50, null).map { Triple(it.entry.target, it.entry.status, it.entry.detail) }.reversed()
        assertEquals(
            listOf(
                Triple("plugins/Foo/old", 200, "mkdir"),
                Triple("plugins/Foo/config.yml → plugins/Foo/old/config.yml", 200, "move: 1 files, 0 folders, 5 bytes"),
                Triple("plugins/Foo/old → plugins/Foo/copy", 200, "copy: 1 files, 1 folders, 5 bytes"),
                Triple("plugins/Foo/missing.yml", 404, "delete: file_not_found"),
            ),
            audit,
        )
    }

    @Test
    fun `a first operation that fails fails the call, and a deleted file goes to the backups`() = test { fake ->
        fake.root.resolve("notes.txt").writeText("hello")
        val refused = operations(writer, """{"op":"delete","path":"plugins","recursive":true}""", """{"op":"delete","path":"notes.txt"}""")
        assertEquals(HttpStatusCode.Conflict, refused.status)
        assertEquals("in_use", code(refused.bodyAsText()))
        assertTrue(Files.exists(fake.root.resolve("notes.txt")))
        val deleted = json(operations(writer, """{"op":"delete","path":"notes.txt"}""").bodyAsText())["ran"]!!.jsonArray.single().jsonObject
        assertEquals("false", deleted["permanent"]?.jsonPrimitive?.content ?: "false")
        assertEquals("hello", fake.own.resolve(deleted["backup"]!!.jsonPrimitive.content).readText())
        assertEquals(HttpStatusCode.BadRequest, operations(writer).status)
        assertEquals(HttpStatusCode.BadRequest, operations(writer, """{"op":"move","path":"a"}""").status)
    }

    @Test
    fun `operations keep the rules of writes for programs, console files, hidden paths, and logs`() = test { fake ->
        fake.root.resolve("plugins").createDirectories().resolve("Old.jar").writeText("x")
        fake.root.resolve("notes.txt").writeText("echo")
        fake.root.resolve("permissions.yml").writeText("{}")
        fake.root.resolve("plugins/Private").createDirectories().resolve("config.yml").writeText("a: 1")
        fake.root.resolve("logs").createDirectories().resolve("latest.log").writeText("line")
        for (operation in listOf(
            """{"op":"delete","path":"plugins/Old.jar"}""",
            """{"op":"move","path":"notes.txt","to":"run.sh"}""",
            """{"op":"delete","path":"permissions.yml"}""",
        )) {
            val refused = operations(writer, operation)
            assertEquals(HttpStatusCode.Forbidden, refused.status, operation)
            assertEquals("missing_scope", code(refused.bodyAsText()), operation)
        }
        assertEquals("file_denied", code(operations(writer, """{"op":"delete","path":"plugins/Private/config.yml"}""").bodyAsText()))
        assertEquals("file_denied", code(operations(writer, """{"op":"copy","path":"notes.txt","to":"plugins/Private/notes.txt"}""").bodyAsText()))
        assertEquals("file_denied", code(operations(writer, """{"op":"delete","path":"logs/latest.log"}""").bodyAsText()))
        // Copying a log needs logs:read, which the writer lacks and the owner has.
        assertEquals("missing_scope", code(operations(writer, """{"op":"copy","path":"logs/latest.log","to":"latest.log"}""").bodyAsText()))
        assertEquals(HttpStatusCode.OK, operations(owner, """{"op":"copy","path":"logs/latest.log","to":"latest.log"}""").status)
        assertEquals(HttpStatusCode.OK, operations(owner, """{"op":"delete","path":"plugins/Old.jar"}""", """{"op":"move","path":"notes.txt","to":"run.sh"}""").status)
        assertFalse(Files.exists(fake.root.resolve("plugins/Old.jar")))
        assertTrue(Files.exists(fake.root.resolve("run.sh")))
    }

    @Test
    fun `a write makes the folders on the way with createFolders`() = test { fake ->
        val missing = send(writer, "PUT", "write", """{"path":"plugins/New/sub/config.yml","content":"a: 1\n"}""")
        assertEquals(HttpStatusCode.BadRequest, missing.status)
        assertEquals("folder_not_found", code(missing.bodyAsText()))
        val dry = send(writer, "PUT", "write", """{"path":"plugins/New/sub/config.yml","content":"a: 1\n","createFolders":true,"dryRun":true}""")
        assertEquals(HttpStatusCode.OK, dry.status)
        assertFalse(Files.exists(fake.root.resolve("plugins/New")))
        assertEquals(HttpStatusCode.OK, send(writer, "PUT", "write", """{"path":"plugins/New/sub/config.yml","content":"a: 1\n","createFolders":true}""").status)
        assertEquals("a: 1\n", fake.root.resolve("plugins/New/sub/config.yml").readText())
        assertEquals("file_denied", code(send(writer, "PUT", "write", """{"path":"plugins/Private/x/y.yml","content":"a: 1","createFolders":true}""").bodyAsText()))
    }

    private suspend fun ApplicationTestBuilder.download(token: String, vararg query: Pair<String, String>) = client.get("/api/v1/files/download") {
        bearerAuth(token)
        query.forEach { (key, value) -> parameter(key, value) }
    }

    /** A zip's entries by name, folders ending in a slash, with their bytes and modification times. */
    private fun unzip(bytes: ByteArray): Map<String, Pair<ByteArray, FileTime?>> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readAllBytes() to entry.lastModifiedTime)
            }
        }
    }

    @Test
    fun `one file downloads byte for byte with its sha256`() = test { fake ->
        val bytes = ByteArray(300_000) { (it * 31 + it / 7).toByte() }
        fake.root.resolve("world").createDirectories()
        Files.write(fake.root.resolve("world/level.dat"), bytes)
        val answer = download(reader, "path" to "world/level.dat")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertTrue(answer.bodyAsBytes().contentEquals(bytes))
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), answer.headers["X-SHA256"])
        assertEquals("300000", answer.headers[HttpHeaders.ContentLength])
        assertEquals(ContentType.Application.OctetStream, ContentType.parse(answer.headers[HttpHeaders.ContentType]!!).withoutParameters())
        assertContains(answer.headers[HttpHeaders.ContentDisposition]!!, "filename=\"level.dat\"")
    }

    @Test
    fun `a folder downloads as a zip of what the client may read`() = test { fake ->
        val modified = FileTime.from(Instant.parse("2026-01-02T03:04:05Z"))
        for (path in listOf("server.properties", "logs/latest.log", "plugins/TAB/config.yml", "plugins/Private/key.yml", "plugins/Public/key.secret", "world/region/r.0.0.mca")) {
            fake.root.resolve(path).parent.createDirectories()
            fake.root.resolve(path).writeText("text of $path")
            Files.setLastModifiedTime(fake.root.resolve(path), modified)
        }
        fake.root.resolve("world/empty").createDirectories()
        fake.own.resolve("config.yml").writeText("tokens: []")
        val answer = download(reader)
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals(ContentType.Application.Zip, ContentType.parse(answer.headers[HttpHeaders.ContentType]!!).withoutParameters())
        assertContains(answer.headers[HttpHeaders.ContentDisposition]!!, "server.zip")
        val zip = unzip(answer.bodyAsBytes())
        assertEquals(
            listOf("plugins/", "plugins/Public/", "plugins/TAB/", "plugins/TAB/config.yml", "server.properties", "world/", "world/empty/", "world/region/", "world/region/r.0.0.mca"),
            zip.keys.sorted(),
        )
        assertEquals("text of world/region/r.0.0.mca", zip.getValue("world/region/r.0.0.mca").first.decodeToString())
        assertEquals(modified.toInstant(), zip.getValue("server.properties").second!!.toInstant())
        assertTrue(unzip(download(owner).bodyAsBytes()).containsKey("logs/latest.log"))
        assertEquals(listOf("logs/", "logs/latest.log"), unzip(download(logger).bodyAsBytes()).keys.sorted())
        // Several paths and a name: only matching files, each once however the paths overlap.
        val picked = client.get("/api/v1/files/download") {
            bearerAuth(reader)
            parameter("path", "plugins")
            parameter("path", "plugins/TAB")
            parameter("path", "world")
            parameter("name", "**/*.{yml,mca}")
        }
        assertContains(picked.headers[HttpHeaders.ContentDisposition]!!, "files.zip")
        assertEquals(listOf("plugins/TAB/config.yml", "world/region/r.0.0.mca"), unzip(picked.bodyAsBytes()).keys.sorted())
        assertContains(download(reader, "path" to "world").headers[HttpHeaders.ContentDisposition]!!, "world.zip")
        assertEquals(HttpStatusCode.NotFound, download(reader, "path" to "world", "name" to "*.json").status)
    }

    @Test
    fun `closed paths and logs without logs read don't download`() = test { fake ->
        for (path in listOf("logs/latest.log", "plugins/Private/key.yml", "plugins/Public/key.secret")) {
            fake.root.resolve(path).parent.createDirectories()
            fake.root.resolve(path).writeText("x")
        }
        fake.own.resolve("config.yml").writeText("tokens: []")
        for (path in listOf("logs", "logs/latest.log")) assertEquals("missing_scope", code(download(reader, "path" to path).bodyAsText()), path)
        assertEquals(HttpStatusCode.Forbidden, download(logger, "path" to "plugins").status)
        for (path in listOf("plugins/Private", "plugins/Private/key.yml", "plugins/Public/key.secret", "plugins/WorldAPI", "plugins/WorldAPI/config.yml", "../outside")) {
            assertTrue(download(owner, "path" to path).status.value in setOf(400, 403), path)
        }
        assertEquals(HttpStatusCode.NotFound, download(owner, "path" to "missing.txt").status)
    }

    @Test
    fun `more than limits maxDownloadBytes answers 413 before sending`() = test(config.copy(limits = config.limits.copy(maxDownloadBytes = 10))) { fake ->
        fake.root.resolve("world").createDirectories()
        fake.root.resolve("world/a.dat").writeText("0123456789abc")
        fake.root.resolve("small.txt").writeText("tiny")
        for (path in listOf("world/a.dat", "world")) {
            val answer = download(reader, "path" to path)
            assertEquals(HttpStatusCode.PayloadTooLarge, answer.status, path)
            assertEquals("too_large", code(answer.bodyAsText()), path)
            assertContains(answer.bodyAsText(), "13 bytes")
            assertContains(answer.bodyAsText(), "limits.maxDownloadBytes")
        }
        assertEquals("tiny", download(reader, "path" to "small.txt").bodyAsText())
    }

    private suspend fun ApplicationTestBuilder.upload(token: String, body: ByteArray, vararg query: Pair<String, String>) = client.put("/api/v1/files/upload") {
        bearerAuth(token)
        query.forEach { (name, value) -> parameter(name, value) }
        contentType(ContentType.Application.OctetStream)
        setBody(body)
    }

    private suspend fun ApplicationTestBuilder.fetch(token: String, vararg fields: Pair<String, Any>) = client.post("/api/v1/files/fetch") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(JsonObject(fields.associate { (name, value) ->
            name to when (value) {
                is Boolean -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        }).toString())
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { out ->
            for ((name, text) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
    }.toByteArray()

    private fun sha256(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private val image = byteArrayOf(-119, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d)

    @Test
    fun `an upload puts a binary file in place and replaces one only with overwrite`() = test { fake ->
        val made = upload(writer, image, "path" to "server-icon.png")
        assertEquals(HttpStatusCode.OK, made.status, made.bodyAsText())
        val answer = json(made.bodyAsText())
        assertEquals(sha256(image), answer["sha256"]!!.jsonPrimitive.content)
        assertEquals("false", answer["text"]!!.jsonPrimitive.content)
        assertEquals("true", answer["created"]!!.jsonPrimitive.content)
        assertTrue(image.contentEquals(Files.readAllBytes(fake.root.resolve("server-icon.png"))))
        val other = image + byteArrayOf(1, 2, 3)
        val refused = upload(writer, other, "path" to "server-icon.png")
        assertEquals(HttpStatusCode.Conflict, refused.status)
        assertEquals("file_exists", code(refused.bodyAsText()))
        assertTrue(image.contentEquals(Files.readAllBytes(fake.root.resolve("server-icon.png"))))
        val mismatch = upload(writer, other, "path" to "server-icon.png", "overwrite" to "true", "sha256" to sha256(image))
        assertEquals("sha256_mismatch", code(mismatch.bodyAsText()))
        assertTrue(image.contentEquals(Files.readAllBytes(fake.root.resolve("server-icon.png"))))
        assertEquals(HttpStatusCode.OK, upload(writer, other, "path" to "server-icon.png", "overwrite" to "true", "sha256" to sha256(other)).status)
        assertTrue(other.contentEquals(Files.readAllBytes(fake.root.resolve("server-icon.png"))))
        // The temporary file went into place: nothing is left beside it.
        assertEquals(listOf("plugins", "server-icon.png"), Files.list(fake.root).use { it.toList() }.map { it.fileName.toString() }.sorted())
    }

    @Test
    fun `a jar needs host execute, alone or in a zip, and says it needs a restart`() = test { fake ->
        fake.root.resolve("plugins").createDirectories()
        val jar = byteArrayOf(0x50, 0x4b, 3, 4, 0, 0)
        val alone = upload(writer, jar, "path" to "plugins/New.jar")
        assertEquals(HttpStatusCode.Forbidden, alone.status)
        assertContains(alone.bodyAsText(), "host:execute")
        val zipped = upload(writer, zipOf("New.jar" to "x", "New/config.yml" to "a: 1"), "path" to "plugins", "extract" to "true")
        assertEquals(HttpStatusCode.Forbidden, zipped.status)
        assertContains(zipped.bodyAsText(), "host:execute")
        assertFalse(Files.exists(fake.root.resolve("plugins/New.jar")))
        assertFalse(Files.exists(fake.root.resolve("plugins/New")))
        // A fetch is refused before anything downloads.
        fake.api.fetcher = Fetcher(check = { error("fetched without host:execute") })
        val fetched = fetch(writer, "url" to "https://cdn.modrinth.com/a.jar", "path" to "plugins/New.jar")
        assertEquals(HttpStatusCode.Forbidden, fetched.status)
        assertContains(fetched.bodyAsText(), "host:execute")
        val placed = upload(owner, jar, "path" to "plugins/New.jar")
        assertEquals(HttpStatusCode.OK, placed.status)
        assertEquals("RESTART", json(placed.bodyAsText())["apply"]!!.jsonObject["how"]!!.jsonPrimitive.content.uppercase())
    }

    @Test
    fun `a text upload is checked and backed up as a write is`() = test { fake ->
        fake.root.resolve("plugins/Some").createDirectories().resolve("config.yml").writeText("a: 1\n")
        val broken = upload(writer, "a: [1\n".toByteArray(), "path" to "plugins/Some/config.yml", "overwrite" to "true")
        assertEquals(HttpStatusCode.BadRequest, broken.status)
        assertEquals("invalid_syntax", code(broken.bodyAsText()))
        val dry = json(upload(writer, "a: 2\n".toByteArray(), "path" to "plugins/Some/config.yml", "overwrite" to "true", "dryRun" to "true").bodyAsText())
        assertEquals("true", dry["dryRun"]!!.jsonPrimitive.content)
        assertContains(dry["diff"]!!.jsonPrimitive.content, "+a: 2")
        assertEquals("a: 1\n", fake.root.resolve("plugins/Some/config.yml").readText())
        val saved = json(upload(writer, "a: 2\n".toByteArray(), "path" to "plugins/Some/config.yml", "overwrite" to "true").bodyAsText())
        assertEquals("true", saved["text"]!!.jsonPrimitive.content)
        assertEquals("yaml", saved["checkedAs"]!!.jsonPrimitive.content)
        assertEquals("a: 1\n", Files.readString(fake.own.resolve(saved["backup"]!!.jsonPrimitive.content)))
        assertEquals("a: 2\n", fake.root.resolve("plugins/Some/config.yml").readText())
        val forced = json(upload(writer, "a: [1\n".toByteArray(), "path" to "plugins/Some/config.yml", "overwrite" to "true", "force" to "true").bodyAsText())
        assertTrue(forced["warnings"]!!.jsonArray.isNotEmpty())
    }

    @Test
    fun `extract unpacks a zip and refuses one that slips out`() = test { fake ->
        fake.root.resolve("world/datapacks").createDirectories()
        val slip = upload(writer, zipOf("pack.mcmeta" to "{}", "../../evil.txt" to "x"), "path" to "world/datapacks/x", "extract" to "true")
        assertEquals(HttpStatusCode.BadRequest, slip.status)
        assertEquals("unsafe_entry", code(slip.bodyAsText()))
        assertFalse(Files.exists(fake.root.resolve("world/datapacks/x")))
        assertFalse(Files.exists(fake.root.resolve("evil.txt")))
        val zip = zipOf("pack.mcmeta" to "{\"pack\": {}}", "data/x/function/a.mcfunction" to "say hi")
        val done = upload(writer, zip, "path" to "world/datapacks/x", "extract" to "true")
        assertEquals(HttpStatusCode.OK, done.status, done.bodyAsText())
        val answer = json(done.bodyAsText())
        assertEquals("2", answer["extracted"]!!.jsonObject["files"]!!.jsonPrimitive.content)
        assertEquals(sha256(zip), answer["sha256"]!!.jsonPrimitive.content)
        assertEquals("say hi", fake.root.resolve("world/datapacks/x/data/x/function/a.mcfunction").readText())
        assertEquals("file_exists", code(upload(writer, zip, "path" to "world/datapacks/x", "extract" to "true").bodyAsText()))
        assertEquals(HttpStatusCode.OK, upload(writer, zip, "path" to "world/datapacks/x", "extract" to "true", "overwrite" to "true").status)
        // WorldAPI's spool folder keeps nothing.
        assertEquals(emptyList(), Files.list(fake.own.resolve("cache/uploads")).use { it.toList() })
    }

    @Test
    fun `uploads over limits maxUploadBytes and zips over the extract limits answer 413`() = test(
        config.copy(limits = config.limits.copy(maxUploadBytes = 1_000, maxExtractFiles = 2)),
    ) { fake ->
        val big = upload(writer, ByteArray(1_001) { 1 }, "path" to "big.bin")
        assertEquals(HttpStatusCode.PayloadTooLarge, big.status)
        assertEquals("too_large", code(big.bodyAsText()))
        assertFalse(Files.exists(fake.root.resolve("big.bin")))
        val many = upload(writer, zipOf("a" to "", "b" to "", "c" to ""), "path" to "many", "extract" to "true")
        assertEquals(HttpStatusCode.PayloadTooLarge, many.status)
        assertContains(many.bodyAsText(), "limits.maxExtractFiles")
        assertFalse(Files.exists(fake.root.resolve("many")))
    }

    @Test
    fun `a fetch refuses inside addresses and checks sha256`() = test { fake ->
        for (url in listOf("https://127.0.0.1:8110/api", "http://127.0.0.1:8110/api", "http://169.254.169.254/latest/meta-data", "ftp://example.com/a.jar")) {
            val refused = fetch(owner, "url" to url, "path" to "a.bin")
            assertEquals(HttpStatusCode.BadRequest, refused.status, url)
            assertEquals("address_refused", code(refused.bodyAsText()), url)
        }
        val server = LocalServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/a.bin") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, image.size.toLong())
            exchange.responseBody.use { it.write(image) }
        }
        server.start()
        try {
            fake.api.fetcher = Fetcher(check = { null })
            val url = "http://127.0.0.1:${server.address.port}/a.bin?key=secret"
            val wrong = fetch(writer, "url" to url, "path" to "a.png", "sha256" to "0".repeat(64))
            assertEquals("sha256_mismatch", code(wrong.bodyAsText()))
            assertFalse(Files.exists(fake.root.resolve("a.png")))
            val got = fetch(writer, "url" to url, "path" to "icons/a.png", "sha256" to sha256(image), "createFolders" to true)
            assertEquals(HttpStatusCode.OK, got.status, got.bodyAsText())
            val source = json(got.bodyAsText())["source"]!!.jsonObject
            assertEquals("image/png", source["contentType"]!!.jsonPrimitive.content)
            assertEquals("http://127.0.0.1:${server.address.port}/a.bin", source["url"]!!.jsonPrimitive.content)
            assertTrue(image.contentEquals(Files.readAllBytes(fake.root.resolve("icons/a.png"))))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `files fetch httpsOnly refuses plain http`() = test(config.copy(files = config.files.copy(fetch = FetchSettings(httpsOnly = true)))) {
        val refused = fetch(owner, "url" to "http://example.com/a.jar", "path" to "a.jar")
        assertEquals("address_refused", code(refused.bodyAsText()))
        assertContains(refused.bodyAsText(), "only https://")
    }
}
