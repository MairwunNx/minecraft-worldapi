package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.files.ConfigValues
import com.mairwunnx.worldapi.files.Glob
import com.mairwunnx.worldapi.files.ServerFiles
import com.mairwunnx.worldapi.files.ServerFiles.Access
import com.mairwunnx.worldapi.files.Snbt
import com.mairwunnx.worldapi.stats.Nbt
import com.mairwunnx.worldapi.stats.NbtList
import com.mairwunnx.worldapi.routes.numbered
import io.ktor.http.HttpStatusCode
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

class FilesTest {
    private val root: Path = Files.createTempDirectory("server")
    private val own = root.resolve("plugins/WorldAPI").createDirectories()
    private val files = ServerFiles(root, own, own.resolve("backups"))

    private fun status(block: () -> Unit) = assertFailsWith<ApiException> { block() }.status.value

    private val player = linkedMapOf<String, Any>(
        "DataVersion" to 4189,
        "Pos" to NbtList(6, listOf(12.5, 64.0, -3.25)),
        "Inventory" to NbtList(Nbt.COMPOUND, listOf(linkedMapOf<String, Any>("Slot" to 0.toByte(), "id" to "minecraft:diamond", "count" to 3))),
        "UUID" to intArrayOf(1, 2, 3, 4),
        "Brain" to linkedMapOf<String, Any>("memories" to linkedMapOf<String, Any>()),
        "name with space" to "Say \"hi\"\n",
        "Health" to 20.0f, "Air" to 300.toShort(), "Seed" to 42L,
    )

    @Test
    fun `NBT turns into indented SNBT, a short compound or list on one line`() {
        val expected = """
            {
                DataVersion: 4189,
                Pos: [12.5d, 64.0d, -3.25d],
                Inventory: [{Slot: 0b, id: "minecraft:diamond", count: 3}],
                UUID: [I; 1, 2, 3, 4],
                Brain: {memories: {}},
                "name with space": "Say \"hi\"\n",
                Health: 20.0f,
                Air: 300s,
                Seed: 42L
            }
        """.trimIndent()
        // The whole compound is longer than a line, so it opens; each entry fits on one.
        assertEquals(expected, Snbt.lines(player).joinToString("\n"))
        val wide = Snbt.lines(linkedMapOf<String, Any>("Heights" to LongArray(60) { it * 1_000_000L })).toList()
        assertEquals("    Heights: [L;", wide[1])
        assertTrue(wide.all { it.length <= 100 }, wide.joinToString("\n"))
        assertEquals(LongArray(60) { it * 1_000_000L }.joinToString(", ") { "${it}L" }, wide.drop(2).dropLast(2).joinToString(" ") { it.trim() })
    }

    @Test
    fun `level dat, playerdata, and structures read as SNBT with offset, limit, and grep`() {
        val world = root.resolve("world/playerdata").createDirectories().parent
        val gzipped = Nbt.gzip(player)
        Files.write(world.resolve("playerdata/u.dat"), gzipped)
        Files.write(world.resolve("level.dat"), Nbt.gzip(linkedMapOf("Data" to linkedMapOf<String, Any>("LevelName" to "world"))))
        val all = files.read(world.resolve("playerdata/u.dat"), 1, 200, null, null, 0, 2_000, 100_000)
        assertEquals("snbt", all.format)
        assertEquals(ServerFiles.sha256(gzipped), all.sha256)
        assertEquals(11, all.totalLines)
        assertEquals("    Pos: [12.5d, 64.0d, -3.25d],", all.lines[2].second)
        val page = files.read(world.resolve("playerdata/u.dat"), 3, 2, null, null, 0, 2_000, 100_000)
        assertEquals(listOf(3, 4), page.lines.map { it.first })
        assertEquals(5, page.nextOffset)
        val grep = files.read(world.resolve("playerdata/u.dat"), 1, 10, null, Regex("diamond"), 1, 2_000, 100_000)
        assertEquals(1, grep.matches)
        assertEquals(listOf(3, 4, 5), grep.lines.map { it.first })
        assertEquals(listOf(1 to "{", 2 to "    Data: {LevelName: \"world\"}", 3 to "}"), files.read(world.resolve("level.dat"), 1, 200, null, null, 0, 2_000, 100_000).lines)
        // A structure saved without gzip reads the same.
        val raw = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPInputStream(gzipped.inputStream()).copyTo(raw)
        Files.write(root.resolve("house.nbt"), raw.toByteArray())
        assertEquals(all.lines, files.read(root.resolve("house.nbt"), 1, 200, null, null, 0, 2_000, 100_000).lines)
    }

    @Test
    fun `a dat file that isn't NBT reads as text or answers binary_file`() {
        root.resolve("notes.dat").writeText("plain text")
        val text = files.read(root.resolve("notes.dat"), 1, 10, null, null, 0, 2_000, 100_000)
        assertNull(text.format)
        assertEquals("plain text", text.lines.single().second)
        Files.write(root.resolve("broken.dat"), byteArrayOf(0x0a, 0, 0, 0x63, 0, 0))
        val broken = assertFailsWith<ApiException> { files.read(root.resolve("broken.dat"), 1, 10, null, null, 0, 2_000, 100_000) }
        assertEquals("binary_file", broken.code)
        // A length past the limit stops before it allocates anything.
        Files.write(root.resolve("huge.nbt"), byteArrayOf(0x0a, 0, 0, 0x07, 0, 1, 0x61, 0x7f, -1, -1, -1))
        val huge = assertFailsWith<ApiException> { files.read(root.resolve("huge.nbt"), 1, 10, null, null, 0, 2_000, 100_000) }
        assertEquals(413, huge.status.value)
        assertFailsWith<Snbt.TooLarge> { Snbt.read(root.resolve("house.nbt").also { Files.write(it, Nbt.gzip(player)) }, maxBytes = 20) }
    }

    @Test
    fun `a world's player folders are told apart from a plugin's`() {
        val world = root.resolve("world").createDirectories()
        Files.write(world.resolve("level.dat"), Nbt.gzip(linkedMapOf("Data" to linkedMapOf<String, Any>())))
        for (path in listOf("world/playerdata", "world/playerdata/u.dat", "world/advancements/u.json", "world/stats/u.json", "world/players/data/u.dat", "world/PlayerData/u.dat")) {
            assertTrue(files.playerData(root.resolve(path)), path)
        }
        for (path in listOf("world", "world/level.dat", "world/region/r.0.0.mca", "plugins/Some/stats/u.json", "stats/u.json", "other/playerdata/u.dat")) {
            assertFalse(files.playerData(root.resolve(path)), path)
        }
    }

    @Test
    fun `a singleplayer game shares only its world's save, config, and logs`() {
        val game = Files.createTempDirectory("game")
        val save = game.resolve("saves/My World").createDirectories()
        game.resolve("saves/Other").createDirectories()
        val data = save.resolve("worldapi").createDirectories()
        val config = game.resolve("config/worldapi").createDirectories()
        Files.writeString(game.resolve("options.txt"), "fov:70")
        Files.writeString(save.resolve("level.json"), "{}")
        Files.writeString(game.resolve("config/sodium.json"), "{}")
        val single = ServerFiles(game, config, config.resolve("backups"), listOf(data), listOf("saves/My World", "config", "logs"))
        assertEquals(save.resolve("level.json"), single.resolve("saves/My World/level.json", Access.READ))
        assertEquals(game.resolve("config/sodium.json"), single.resolve("config/sodium.json", Access.READ))
        assertEquals(403, status { single.resolve("options.txt", Access.READ) })
        assertEquals(403, status { single.resolve("saves/Other/level.dat", Access.READ) })
        assertEquals(403, status { single.resolve("saves/My World/worldapi/tokens.yml", Access.READ) })
        assertEquals(403, status { single.resolve("config/worldapi/config.yml", Access.READ) })
        // The folders on the way list only what leads somewhere shared.
        assertEquals(listOf("My World"), single.list(game.resolve("saves"), 100).first.map { it.name })
        assertEquals(listOf("config", "saves"), single.list(game, 100).first.map { it.name })
    }

    @Test
    fun `paths stay inside the server folder`() {
        assertEquals(400, status { files.resolve("../etc/passwd", Access.READ) })
        assertEquals(400, status { files.resolve("plugins/../../x.yml", Access.READ) })
        assertEquals(root.resolve("server.properties"), files.resolve("/server.properties", Access.READ))
        assertEquals(root.resolve("config/paper-global.yml"), files.resolve("config\\paper-global.yml", Access.READ))
    }

    @Test
    fun `symlinks out of the server folder are refused`() {
        val outside = Files.createTempDirectory("outside").resolve("secret.yml").apply { writeText("a: 1") }
        Files.createSymbolicLink(root.resolve("link.yml"), outside)
        Files.createSymbolicLink(root.resolve("dir"), outside.parent)
        assertEquals(403, status { files.resolve("link.yml", Access.READ) })
        assertEquals(403, status { files.resolve("dir/secret.yml", Access.READ) })
    }

    @Test
    fun `WorldAPI's folder and backups are never shared, other plugins' secrets are`() {
        own.resolve("config.yml").writeText("tokens: []")
        assertEquals(403, status { files.resolve("plugins/WorldAPI/config.yml", Access.READ) })
        assertEquals(403, status { files.resolve("plugins/WorldAPI", Access.READ) })
        assertEquals(403, status { files.resolve("plugins/WorldAPI/backups/bukkit.yml", Access.WRITE) })
        assertEquals(403, status { files.resolve("plugins/WorldAPI/backups/bukkit.yml/x.yml", Access.READ) })
        for (path in listOf(".env", "plugins/Plan/.secret/x.yml", "plugins/Some/tokens.yml", "plugins/Some/data.db", "server.key", "plugins/X.jar")) {
            assertEquals(root.resolve(path), files.resolve(path, Access.READ), path)
            assertTrue(files.allows(root.resolve(path), Access.READ), path)
        }
        val (entries, _) = files.list(root.resolve("plugins"), 100)
        assertTrue(entries.none { it.name == "WorldAPI" })
    }

    @Test
    fun `files hidden in config are off limits like WorldAPI's folder`() {
        var patterns = listOf("*.db", "secrets", "plugins/LuckPerms/**", "world/playerdata/*.dat")
        val hiding = ServerFiles(root, own, own.resolve("backups")) { patterns }
        for (path in listOf("plugins/Some/data.DB", "secrets", "plugins/Some/secrets/a.yml", "plugins/LuckPerms", "plugins/luckperms/config.yml", "world/playerdata/abc.dat")) {
            assertEquals(403, status { hiding.resolve(path, Access.READ) }, path)
            assertEquals(403, status { hiding.resolve(path, Access.WRITE) }, path)
        }
        for (path in listOf("plugins/Some/data.yml", "plugins/LuckPermsAddon/config.yml", "world/playerdata/abc.dat_old", "world/level.dat")) {
            assertEquals(root.resolve(path), hiding.resolve(path, Access.READ), path)
        }
        root.resolve("plugins/LuckPerms").createDirectories()
        root.resolve("plugins/Shown").createDirectories()
        assertEquals(listOf("Shown"), hiding.list(root.resolve("plugins"), 100).first.map { it.name })
        // config.yml reloads: the new list counts at once.
        patterns = emptyList()
        assertEquals(listOf("LuckPerms", "Shown"), hiding.list(root.resolve("plugins"), 100).first.map { it.name })
    }

    private fun tree(vararg paths: String) {
        for (path in paths) {
            val file = root.resolve(path)
            if (path.endsWith("/")) file.createDirectories() else { file.parent.createDirectories(); file.writeText("x") }
        }
    }

    @Test
    fun `depth walks folders before files, each folder followed by what it holds`() {
        tree("plugins/TAB/config.yml", "plugins/TAB/groups.yml", "plugins/Plan/Plan.db", "plugins/Plan/web/index.html", "plugins/a.jar", "server.properties", "world/")
        val one = files.tree(root, depth = 1).entries.map { it.path }
        assertEquals(listOf("plugins", "world", "server.properties"), one)
        val listing = files.tree(root, depth = 3)
        assertEquals(
            listOf(
                "plugins", "plugins/Plan", "plugins/Plan/web", "plugins/Plan/Plan.db", "plugins/TAB", "plugins/TAB/config.yml", "plugins/TAB/groups.yml",
                "plugins/a.jar", "world", "server.properties",
            ),
            listing.entries.map { it.path },
        )
        assertEquals(listOf(1, 2, 3, 3, 2, 3, 3, 2, 1, 1), listing.entries.map { it.depth })
        // WorldAPI's own folder stays out at any depth.
        assertTrue(listing.entries.none { it.path.startsWith("plugins/WorldAPI") })
        assertNull(listing.nextCursor)
    }

    @Test
    fun `a pattern keeps matching files and the folders leading to them`() {
        tree("plugins/TAB/config.yml", "plugins/TAB/x.json", "plugins/Plan/web/index.html", "config/paper-global.YML", "server.properties")
        assertEquals(
            listOf("config", "config/paper-global.YML", "plugins", "plugins/TAB", "plugins/TAB/config.yml"),
            files.tree(root, depth = 5, pattern = Glob("*.yml")).entries.map { it.path },
        )
        assertEquals(listOf("TAB", "config.yml"), files.tree(root.resolve("plugins"), depth = 5, pattern = Glob("**/config.yml")).entries.map { it.name })
        assertEquals(listOf("server.properties"), files.tree(root, depth = 1, pattern = Glob("*.properties")).entries.map { it.path })
    }

    @Test
    fun `a big folder inside the tree comes as a summary`() {
        repeat(60) { tree("world/region/r.$it.0.mca") }
        tree("world/region/notes.txt", "world/region/old/r.0.0.mca", "world/level.dat")
        val listing = files.tree(root, depth = 3)
        val region = listing.entries.single { it.path == "world/region" }
        val summary = assertNotNull(region.collapsed)
        assertEquals(62, summary.files)
        assertEquals(1, summary.folders)
        assertEquals(62L, summary.size)
        assertFalse(summary.sizeAtLeast)
        assertEquals(listOf("mca" to 61, "txt" to 1), summary.extensions)
        assertTrue(listing.entries.none { it.path.startsWith("world/region/") })
        // The folder asked for opens however big it is, and a raised collapseAt opens the subfolder.
        assertEquals(62, files.tree(root.resolve("world/region")).entries.size)
        assertNull(files.tree(root, depth = 3, collapseAt = 100).entries.single { it.path == "world/region" }.collapsed)
        // With a pattern, the summary counts what matches.
        val matched = assertNotNull(files.tree(root, depth = 3, pattern = Glob("*.txt")).entries.single { it.path == "world/region" }.collapsed)
        assertEquals(1, matched.files)
        assertEquals(0, matched.folders)
        // Out of time, the summary counts the folder's own entries and says the numbers are lower bounds.
        val hurried = assertNotNull(files.tree(root, depth = 3, summaryNanos = 0).entries.single { it.path == "world/region" }.collapsed)
        assertTrue(hurried.sizeAtLeast)
        assertEquals(61, hurried.files)
        assertEquals(1, hurried.folders)
    }

    @Test
    fun `pages go through the tree without gaps or repeats`() {
        repeat(7) { tree("a/f$it.yml") }
        repeat(5) { tree("b/c/g$it.yml") }
        tree("z.yml", "B.txt")
        val whole = files.tree(root, depth = 5, limit = 1_000).entries.map { it.path }
        for (pattern in listOf(null, Glob("*.yml"))) {
            val expected = files.tree(root, depth = 5, pattern = pattern, limit = 1_000).entries.map { it.path }
            for (size in 1..5) {
                val seen = mutableListOf<String>()
                var cursor: String? = null
                do {
                    val page = files.tree(root, depth = 5, pattern = pattern, limit = size, cursor = cursor)
                    assertTrue(page.entries.size <= size)
                    seen += page.entries.map { it.path }
                    cursor = page.nextCursor
                } while (cursor != null)
                assertEquals(expected, seen, "pages of $size with $pattern")
            }
        }
        assertEquals(whole.size, whole.distinct().size)
        // An entry removed between pages doesn't throw the next page off.
        val first = files.tree(root, depth = 5, limit = 3)
        assertEquals(listOf("a", "a/f0.yml", "a/f1.yml"), first.entries.map { it.path })
        Files.delete(root.resolve("a/f1.yml"))
        assertEquals("a/f2.yml", files.tree(root, depth = 5, limit = 3, cursor = first.nextCursor).entries.first().path)
        assertEquals(400, status { files.tree(root, cursor = "nonsense!") })
    }

    @Test
    fun `folders the client may not enter stay closed and out of summaries`() {
        tree("logs/latest.log", "plugins/TAB/config.yml")
        val noLogs = files.tree(root, depth = 2) { !it.startsWith("logs") }.entries.map { it.path }
        assertEquals(listOf("logs", "plugins", "plugins/TAB"), noLogs)
        val onlyLogs = files.tree(root, depth = 2) { it.startsWith("logs") }.entries.map { it.path }
        assertEquals(listOf("logs", "logs/latest.log", "plugins"), onlyLogs)
        repeat(3) { tree("plugins/TAB/hidden/x$it.yml", "plugins/TAB/f$it.yml") }
        val summary = assertNotNull(files.tree(root, depth = 3, collapseAt = 2) { it != "plugins/TAB/hidden" }.entries.single { it.path == "plugins/TAB" }.collapsed)
        assertEquals(4, summary.files)
        assertEquals(0, summary.folders)
    }

    @Test
    fun `links out of the server folder don't list or count`() {
        val outside = Files.createTempDirectory("outside")
        repeat(3) { outside.resolve("o$it.yml").writeText("x") }
        tree("plugins/a.yml")
        Files.createSymbolicLink(root.resolve("plugins/out"), outside)
        Files.createSymbolicLink(root.resolve("plugins/own"), own)
        assertEquals(listOf("plugins", "plugins/a.yml"), files.tree(root, depth = 5).entries.map { it.path })
    }

    @Test
    fun `programs are told apart by their extension in any case`() {
        for (name in listOf("a.jar", "A.JAR", "B.class", "run.sh", "x.bat", "x.cmd", "x.ps1", "x.exe", "lib.so", "lib.dll", "lib.dylib")) assertTrue(files.program(root.resolve(name)), name)
        for (name in listOf("a.yml", "jar", "a.jar.txt", "x.json", "x")) assertFalse(files.program(root.resolve(name)), name)
        // Writing one is a question of permissions, not of the file.
        assertTrue(files.allows(root.resolve("plugins/New.jar"), Access.WRITE))
    }

    @Test
    fun `logs and server-owned files can be read but not written`() {
        root.resolve("logs").createDirectories()
        root.resolve("logs/latest.log").writeText("hello")
        root.resolve("usercache.json").writeText("[]")
        assertTrue(files.allows(root.resolve("logs/latest.log"), Access.READ))
        assertFalse(files.allows(root.resolve("logs/latest.log"), Access.WRITE))
        assertTrue(files.allows(root.resolve("usercache.json"), Access.READ))
        assertFalse(files.allows(root.resolve("usercache.json"), Access.WRITE))
        // The server applies these itself, so they're writable.
        assertTrue(files.allows(root.resolve("ops.json"), Access.WRITE))
        assertEquals("Logs are read-only", files.readOnlyReason(root.resolve("logs/latest.log")))
        assertTrue(files.allows(root.resolve("bukkit.yml"), Access.WRITE))
        assertTrue(files.allows(root.resolve("paper.jar"), Access.READ))
        assertTrue(files.allows(root.resolve("world/region/r.0.0.mca"), Access.READ))
        assertTrue(files.allows(root.resolve("notes.anything"), Access.WRITE))
        // Any letter case: a server's disk may not tell LOGS from logs.
        assertEquals("Logs are read-only", files.readOnlyReason(root.resolve("LOGS/new.txt")))
        assertEquals(403, status { files.requireFile(root.resolve("usercache.json"), Access.WRITE) })
    }

    @Test
    fun `reads page through numbered lines`() {
        val file = root.resolve("big.txt").apply { writeText((1..10).joinToString("\n") { "line $it" }) }
        val first = files.read(file, offset = 1, limit = 3, tail = null, grep = null, context = 0, maxLineChars = 2000, maxBytes = 10_000)
        assertEquals(listOf(1 to "line 1", 2 to "line 2", 3 to "line 3"), first.lines)
        assertEquals(10, first.totalLines)
        assertEquals(4, first.nextOffset)
        val last = files.read(file, offset = 9, limit = 5, tail = null, grep = null, context = 0, maxLineChars = 2000, maxBytes = 10_000)
        assertEquals(listOf(9, 10), last.lines.map { it.first })
        assertNull(last.nextOffset)
        val tail = files.read(file, offset = 1, limit = 200, tail = 2, grep = null, context = 0, maxLineChars = 2000, maxBytes = 10_000)
        assertEquals(listOf(9, 10), tail.lines.map { it.first })
        assertEquals(64, first.sha256!!.length)
    }

    @Test
    fun `grep shows matches with context and pages on`() {
        val file = root.resolve("log.txt").apply { writeText("a\nERROR one\nb\nc\nd\nERROR two\ne\nERROR three") }
        val read = files.read(file, 1, limit = 2, tail = null, grep = Regex("error", RegexOption.IGNORE_CASE), context = 1, maxLineChars = 2000, maxBytes = 10_000)
        assertEquals(listOf(1, 2, 3, 5, 6, 7), read.lines.map { it.first })
        assertEquals(3, read.matches)
        assertEquals(8, read.nextOffset)
        assertEquals("1\ta\n2\tERROR one\n3\tb\n--\n5\td\n6\tERROR two\n7\te\n", numbered(read.lines))
    }

    @Test
    fun `a grep that backtracks forever gives up`() {
        val file = root.resolve("evil.txt").apply { writeText("a".repeat(40) + "!") }
        val started = System.nanoTime()
        val code = status { files.read(file, 1, 10, null, Regex("(.*a){20}$"), 0, 2000, 10_000, grepNanos = 200_000_000L) }
        assertEquals(400, code)
        assertTrue(System.nanoTime() - started < 5_000_000_000L)
    }

    @Test
    fun `long lines are cut and answers stop at the size limit`() {
        val file = root.resolve("wide.txt").apply { writeText("x".repeat(50) + "\nshort\n" + "y".repeat(30)) }
        val read = files.read(file, 1, 200, null, null, 0, maxLineChars = 10, maxBytes = 40)
        assertEquals("xxxxxxxxxx … [cut]", read.lines.first().second)
        assertEquals(1, read.cutLines)
        assertEquals(3, read.nextOffset)
    }

    @Test
    fun `gzip logs read as text and binaries are refused`() {
        val gz = root.resolve("logs").createDirectories().resolve("2026-10-19-1.log.gz")
        GZIPOutputStream(Files.newOutputStream(gz)).use { it.write("first\nsecond\n".toByteArray()) }
        val read = files.read(gz, 1, 10, null, null, 0, 2000, 10_000)
        assertEquals(listOf(1 to "first", 2 to "second"), read.lines)
        assertNull(read.sha256)
        val binary = root.resolve("blob.txt").apply { Files.write(this, byteArrayOf(1, 0, 2)) }
        val error = assertFailsWith<ApiException> { files.read(binary, 1, 10, null, null, 0, 2000, 10_000) }
        assertEquals("binary_file", error.code)
        assertContains(error.message, "3 bytes")
        assertContains(error.message, "/files/download")
        // Only rotated logs unpack: another gzip is a binary like the rest.
        val archive = root.resolve("backup.tar.gz")
        GZIPOutputStream(Files.newOutputStream(archive)).use { it.write("text".toByteArray()) }
        assertEquals("binary_file", assertFailsWith<ApiException> { files.read(archive, 1, 10, null, null, 0, 2000, 10_000) }.code)
    }

    @Test
    fun `writes check the hash, keep backups, and prune them`() {
        val file = root.resolve("bukkit.yml").apply { writeText("a: 1\n") }
        val hash = files.sha256(file)!!
        assertEquals(409, status { files.write(file, "a: 2\n", "0".repeat(64), keep = 2) })
        val written = files.write(file, "a: 2\n", hash, keep = 2)
        assertEquals("a: 2\n", file.readText())
        assertContains(written.backup!!, "backups/bukkit.yml/")
        repeat(3) { files.write(file, "a: ${it + 3}\n", null, keep = 2); Thread.sleep(2) }
        assertEquals(2, Files.list(own.resolve("backups/bukkit.yml")).use { it.count() })
        val created = files.write(root.resolve("new.yml"), "b: 1\n", null, keep = 2)
        assertTrue(created.created)
        assertEquals(400, status { files.write(root.resolve("missing/new.yml"), "", null, keep = 2) })
    }

    @Test
    fun `edits replace text that appears once`() {
        val text = "a: 1\nb: 1\n"
        assertEquals("a: 2\nb: 1\n", ConfigValues.edit(text, listOf(ConfigValues.Edit("a: 1", "a: 2", false))).text)
        assertEquals(400, status { ConfigValues.edit(text, listOf(ConfigValues.Edit(": 1", ": 2", false))) })
        assertEquals("a: 2\nb: 2\n", ConfigValues.edit(text, listOf(ConfigValues.Edit(": 1", ": 2", true))).text)
        assertEquals(400, status { ConfigValues.edit(text, listOf(ConfigValues.Edit("c: 1", "c: 2", false))) })
        // All or nothing: the second edit fails, so the first doesn't count either.
        assertEquals(400, status { ConfigValues.edit(text, listOf(ConfigValues.Edit("a: 1", "a: 2", false), ConfigValues.Edit("zzz", "y", false))) })
    }

    @Test
    fun `edits keep CRLF line endings`() {
        assertEquals("a: 2\r\nb: 1\r\n", ConfigValues.edit("a: 1\r\nb: 1\r\n", listOf(ConfigValues.Edit("a: 1\nb", "a: 2\nb", false))).text)
    }

    @Test
    fun `YAML values change and comments stay`() {
        val text = "# Paper settings\nchunks:\n  # How often to save\n  auto-save-interval: default\n  max: 8\n"
        val result = ConfigValues.set("paper-world-defaults.yml", text, mapOf("chunks.auto-save-interval" to JsonPrimitive(6000), "chunks.max" to JsonNull, "new.key" to JsonPrimitive(true)), com.mairwunnx.worldapi.files.BukkitYaml)
        assertContains(result, "# Paper settings")
        assertContains(result, "# How often to save")
        assertContains(result, "auto-save-interval: 6000")
        assertFalse("max:" in result)
        assertContains(result, "new:\n  key: true")
    }

    @Test
    fun `properties change in place`() {
        val text = "#Minecraft server properties\nmotd=Old\nview-distance=10\n"
        val result = ConfigValues.set("server.properties", text, mapOf("motd" to JsonPrimitive("New"), "pvp" to JsonPrimitive(false), "view-distance" to JsonNull), com.mairwunnx.worldapi.files.BukkitYaml)
        assertEquals("#Minecraft server properties\nmotd=New\npvp=false\n", result)
    }

    @Test
    fun `JSON values set by path`() {
        val result = ConfigValues.set("settings.json", "{\"a\": {\"b\": 1}, \"c\": 2}", mapOf("a.b" to JsonPrimitive(5), "a.d" to JsonPrimitive("x"), "c" to JsonNull), com.mairwunnx.worldapi.files.BukkitYaml)
        assertEquals("{\n  \"a\": {\n    \"b\": 5,\n    \"d\": \"x\"\n  }\n}\n", result)
        assertEquals(400, status { ConfigValues.set("config.toml", "", mapOf("a" to JsonPrimitive(1)), com.mairwunnx.worldapi.files.BukkitYaml) })
    }

    // ---- Search ----

    private val roomy = ServerFiles.Budget(20_000, 256L shl 20, 10_000_000_000L, 8L shl 20)

    private fun searchTree() {
        root.resolve("server.properties").writeText("motd=Hello\nspawn-protection=16\nspawn-radius=10\n")
        root.resolve("plugins/Alpha").createDirectories().resolve("config.yml").writeText("a: 1\nspawn_radius: 5\nb: 2\nc: 3\n")
        root.resolve("plugins/beta").createDirectories().resolve("config.yml").writeText("nothing here\n")
        Files.write(root.resolve("plugins/Alpha/data.bin"), byteArrayOf(115, 112, 97, 119, 110, 0, 1))
    }

    @Test
    fun `a search by name finds files across the tree in order by path`() {
        searchTree()
        val found = files.search(root, Glob("config.yml"), null, 0, 100, false, roomy)
        assertEquals(listOf("plugins/Alpha/config.yml", "plugins/beta/config.yml"), found.found.map { it.path })
        assertNull(found.truncated)
        assertTrue(found.found.all { it.size > 0 && it.modified.isNotEmpty() && it.lines == null })
        // WorldAPI's own folder never shows, not even by name.
        own.resolve("config.yml").writeText("tokens: []")
        assertFalse(files.search(root, Glob("**/*.yml"), null, 0, 100, false, roomy).found.any { it.path.startsWith("plugins/WorldAPI") })
        assertEquals(1, files.search(root, null, null, 0, 1, false, roomy).let { assertEquals("limit", it.truncated); it.found.size })
    }

    @Test
    fun `a grep finds lines numbered as read numbers them, binaries skipped`() {
        searchTree()
        val found = files.search(root, null, Regex("spawn-radius|spawn_radius", RegexOption.IGNORE_CASE), 0, 100, false, roomy)
        assertEquals(listOf("plugins/Alpha/config.yml", "server.properties"), found.found.map { it.path })
        val properties = found.found.last()
        assertEquals(1, properties.matches)
        assertEquals(listOf(3), properties.lines!!.map { it.line })
        assertEquals("spawn-radius=10", properties.lines!!.single().text)
        val read = files.read(root.resolve("server.properties"), 3, 1, null, null, 0, 2_000, 10_000)
        assertEquals(3 to "spawn-radius=10", read.lines.single())
        assertEquals(1, found.skipped)
    }

    @Test
    fun `a grep shows context, and filesOnly counts`() {
        searchTree()
        val withContext = files.search(root.resolve("plugins"), null, Regex("spawn"), 1, 100, false, roomy).found.single()
        assertEquals(listOf(1 to false, 2 to true, 3 to false), withContext.lines!!.map { it.line to it.match })
        val counted = files.search(root, null, Regex("spawn"), 0, 100, true, roomy)
        assertEquals(listOf("plugins/Alpha/config.yml" to 1, "server.properties" to 2), counted.found.map { it.path to it.matches })
        assertTrue(counted.found.all { it.lines == null })
        assertEquals("limit", files.search(root, null, Regex("spawn"), 0, 1, true, roomy).truncated)
    }

    @Test
    fun `the limit counts matching lines and stops with what it found`() {
        root.resolve("many.txt").writeText((1..10).joinToString("\n") { "hit $it" })
        val found = files.search(root, null, Regex("hit"), 0, 3, false, roomy)
        assertEquals("limit", found.truncated)
        assertEquals(listOf(1, 2, 3), found.found.single().lines!!.map { it.line })
        assertEquals(3, found.found.single().matches)
    }

    @Test
    fun `long lines are cut around the match`() {
        root.resolve("long.txt").writeText("x".repeat(3_000) + "needle" + "y".repeat(3_000))
        val text = files.search(root, null, Regex("needle"), 0, 100, false, roomy).found.single().lines!!.single().text
        assertContains(text, "needle")
        assertTrue(text.startsWith("…") && text.endsWith("…"))
        assertEquals(ServerFiles.SEARCH_LINE_CHARS + 2, text.length)
    }

    @Test
    fun `a budget that runs out answers with what was found`() {
        for (i in 1..5) root.resolve("f$i.txt").writeText("match $i\n" + "z".repeat(1_000))
        val files2 = files.search(root, null, Regex("match"), 0, 100, false, ServerFiles.Budget(2, 256L shl 20, 10_000_000_000L, 8L shl 20))
        assertEquals("files", files2.truncated)
        assertEquals(listOf("f1.txt", "f2.txt"), files2.found.map { it.path })
        assertEquals(2, files2.scanned)
        val bytes = files.search(root, null, Regex("match"), 0, 100, false, ServerFiles.Budget(20_000, 2_500, 10_000_000_000L, 8L shl 20))
        assertEquals("bytes", bytes.truncated)
        assertEquals(2, bytes.found.size)
        assertEquals("time", files.search(root, null, Regex("match"), 0, 100, false, ServerFiles.Budget(20_000, 256L shl 20, 0, 8L shl 20)).truncated)
        // A file over the size limit is skipped, not read.
        val small = files.search(root, null, Regex("match"), 0, 100, false, ServerFiles.Budget(20_000, 256L shl 20, 10_000_000_000L, 100))
        assertTrue(small.found.isEmpty())
        assertEquals(5, small.skipped)
    }

    @Test
    fun `a regular expression that backtracks without end times out`() {
        root.resolve("evil.txt").writeText("a".repeat(200) + "!")
        val error = assertFailsWith<ApiException> { files.search(root, null, Regex("(.*a){20}!!"), 0, 100, false, roomy, grepNanos = 50_000_000) }
        assertEquals(400, error.status.value)
        assertEquals("grep_timeout", error.code)
    }

    @Test
    fun `gzip logs read only when asked for`() {
        val logs = root.resolve("logs").createDirectories()
        GZIPOutputStream(Files.newOutputStream(logs.resolve("2026-01-01-1.log.gz"))).use { it.write("old error\n".toByteArray()) }
        logs.resolve("latest.log").writeText("new error\n")
        assertEquals(listOf("logs/latest.log"), files.search(logs, null, Regex("error"), 0, 100, false, roomy).found.map { it.path })
        assertEquals(listOf("logs/2026-01-01-1.log.gz"), files.search(logs, Glob("*.gz"), Regex("error"), 0, 100, false, roomy).found.map { it.path })
        assertEquals(1, files.search(logs.resolve("2026-01-01-1.log.gz"), null, Regex("error"), 0, 100, false, roomy).found.size)
    }

    @Test
    fun `what the client may not see stays out of a search`() {
        searchTree()
        root.resolve("logs").createDirectories().resolve("latest.log").writeText("spawn\n")
        val hiding = ServerFiles(root, own, own.resolve("backups"), hidden = { listOf("plugins/Alpha/**") })
        val found = hiding.search(root, null, Regex("spawn"), 0, 100, false, roomy) { !it.startsWith("logs") }
        assertEquals(listOf("server.properties"), found.found.map { it.path })
    }

    @Test
    fun `a folder link is not followed`() {
        root.resolve("real").createDirectories().resolve("a.txt").writeText("hit")
        Files.createSymbolicLink(root.resolve("loop"), root)
        assertEquals(listOf("real/a.txt"), files.search(root, null, Regex("hit"), 0, 100, false, roomy).found.map { it.path })
    }

    // ---- Moving, copying, deleting, and making folders ----

    private val worlds get() = listOf(root.resolve("world"))
    private val keepAll = { }

    private fun inUse(block: () -> Unit) = assertFailsWith<ApiException> { block() }.let { it.status.value to it.code }

    @Test
    fun `mkdir makes the folders on the way and stops at a file`() {
        val done = files.mkdir(root.resolve("a/b/c"))
        assertTrue(Files.isDirectory(root.resolve("a/b/c")))
        assertEquals(3, done.folders)
        assertFalse(files.mkdir(root.resolve("a/b")).created)
        root.resolve("file.txt").writeText("x")
        assertEquals(409 to "file_exists", inUse { files.mkdir(root.resolve("file.txt/inside")) })
        assertEquals(403, status { files.mkdir(root.resolve("logs/new")) })
        assertFalse(Files.exists(root.resolve("logs")))
    }

    @Test
    fun `a deleted text file goes to the backups, a folder needs recursive and goes for good`() {
        root.resolve("plugins/Foo").createDirectories().resolve("config.yml").writeText("a: 1\n")
        val file = files.delete(root.resolve("plugins/Foo/config.yml"), false, worlds, 10, 1024, keepAll)
        assertFalse(file.permanent)
        assertEquals("a: 1\n", own.resolve(file.backup!!).readText())
        assertFalse(Files.exists(root.resolve("plugins/Foo/config.yml")))

        root.resolve("plugins/Foo/data").createDirectories().resolve("x.txt").writeText("x")
        assertEquals(400 to "folder_not_empty", inUse { files.delete(root.resolve("plugins/Foo"), false, worlds, 10, 1024, keepAll) })
        val folder = files.delete(root.resolve("plugins/Foo"), true, worlds, 10, 1024, keepAll)
        assertTrue(folder.permanent)
        assertEquals(1 to 2, folder.files to folder.folders)
        assertFalse(Files.exists(root.resolve("plugins/Foo")))

        Files.write(root.resolve("level.bin"), byteArrayOf(1, 0, 2))
        assertTrue(files.delete(root.resolve("level.bin"), false, worlds, 10, 1024, keepAll).permanent)
        root.resolve("big.txt").writeText("x".repeat(2048))
        val big = files.delete(root.resolve("big.txt"), false, worlds, 10, 1024, keepAll)
        assertTrue(big.permanent)
        assertNull(big.backup)
    }

    @Test
    fun `the server folder, loaded worlds, their lock, and whole plugin folders are in use`() {
        root.resolve("world/region").createDirectories()
        root.resolve("world/session.lock").writeText("")
        root.resolve("saves/world2").createDirectories()
        for (name in listOf("plugins", "mods", "config", "libraries")) root.resolve(name).createDirectories()
        val nested = listOf(root.resolve("saves/world2"))
        assertEquals(409 to "in_use", inUse { files.delete(root, true, worlds, 10, 1024, keepAll) })
        assertEquals(409 to "in_use", inUse { files.delete(root.resolve("world"), true, worlds, 10, 1024, keepAll) })
        assertEquals(409 to "in_use", inUse { files.delete(root.resolve("saves"), true, nested, 10, 1024, keepAll) })
        assertEquals(409 to "in_use", inUse { files.delete(root.resolve("world/session.lock"), false, worlds, 10, 1024, keepAll) })
        assertEquals(409 to "in_use", inUse { files.move(root.resolve("world"), root.resolve("world-old"), false, worlds, 10, 1024, keepAll) })
        for (name in listOf("plugins", "mods", "config", "libraries")) {
            assertEquals(409 to "in_use", inUse { files.delete(root.resolve(name), true, worlds, 10, 1024, keepAll) }, name)
        }
        // On a file system that ignores case (Windows, macOS), PLUGINS is plugins/ itself. On Linux it's another
        // folder, so it's made here: the guard ignores case either way.
        root.resolve("PLUGINS").createDirectories()
        assertEquals(409 to "in_use", inUse { files.delete(root.resolve("PLUGINS"), true, worlds, 10, 1024, keepAll) })
        root.resolve("lock.txt").writeText("x")
        assertEquals(409 to "in_use", inUse { files.move(root.resolve("lock.txt"), root.resolve("world/session.lock"), true, worlds, 10, 1024, keepAll) })
        assertTrue(Files.exists(root.resolve("world/session.lock")))
        // What a world holds can go: a region file, a data pack.
        root.resolve("world/region/r.0.0.mca").writeText("x")
        files.delete(root.resolve("world/region/r.0.0.mca"), false, worlds, 10, 1024, keepAll)
        // A world the server hasn't loaded can go too.
        assertTrue(files.delete(root.resolve("saves"), true, worlds, 10, 1024, keepAll).permanent)
    }

    @Test
    fun `a move renames files and folders, never into itself or over what's there unless asked`() {
        root.resolve("plugins/Foo").createDirectories().resolve("config.yml").writeText("old: 1\n")
        files.move(root.resolve("plugins/Foo/config.yml"), root.resolve("plugins/Foo/config.yml.bak"), false, worlds, 10, 1024, keepAll)
        assertEquals("old: 1\n", root.resolve("plugins/Foo/config.yml.bak").readText())
        val folder = files.move(root.resolve("plugins/Foo"), root.resolve("plugins/Bar"), false, worlds, 10, 1024, keepAll)
        assertEquals(1 to 1, folder.files to folder.folders)
        assertTrue(Files.exists(root.resolve("plugins/Bar/config.yml.bak")))
        assertEquals(400 to "invalid_path", inUse { files.move(root.resolve("plugins/Bar"), root.resolve("plugins/Bar/inner"), false, worlds, 10, 1024, keepAll) })

        root.resolve("a.txt").writeText("a")
        root.resolve("b.txt").writeText("b")
        assertEquals(409 to "file_exists", inUse { files.move(root.resolve("a.txt"), root.resolve("b.txt"), false, worlds, 10, 1024, keepAll) })
        val replaced = files.move(root.resolve("a.txt"), root.resolve("b.txt"), true, worlds, 10, 1024, keepAll)
        assertEquals("a", root.resolve("b.txt").readText())
        assertNotNull(replaced.backup)
        assertEquals(409 to "file_exists", inUse { files.move(root.resolve("b.txt"), root.resolve("plugins/Bar"), true, worlds, 10, 1024, keepAll) })
        assertEquals(404 to "folder_not_found", inUse { files.move(root.resolve("b.txt"), root.resolve("nowhere/b.txt"), false, worlds, 10, 1024, keepAll) })

        // Only the letter case changes, also on a disk that ignores it.
        files.move(root.resolve("b.txt"), root.resolve("B.txt"), false, worlds, 10, 1024, keepAll)
        assertEquals(listOf("B.txt"), Files.list(root).use { s -> s.toList() }.map { it.fileName.toString() }.filter { it.endsWith(".txt") })
    }

    @Test
    fun `a copy takes a folder whole, within the limit, without links`() {
        root.resolve("world/datapacks/pack/data").createDirectories().resolve("a.json").writeText("{}")
        root.resolve("world/datapacks/pack/pack.mcmeta").writeText("{}")
        val done = files.copy(root.resolve("world/datapacks/pack"), root.resolve("world/datapacks/pack2"), false, worlds, 10, 1024, 1 shl 20, keepAll)
        assertEquals(2 to 2, done.files to done.folders)
        assertEquals("{}", root.resolve("world/datapacks/pack2/data/a.json").readText())
        assertTrue(Files.exists(root.resolve("world/datapacks/pack/pack.mcmeta")))

        assertEquals(400 to "too_large", inUse { files.copy(root.resolve("world/datapacks/pack"), root.resolve("pack3"), false, worlds, 10, 1024, 3, keepAll) })
        assertFalse(Files.exists(root.resolve("pack3")))
        assertEquals(409 to "file_exists", inUse { files.copy(root.resolve("world/datapacks/pack"), root.resolve("world/datapacks/pack2"), true, worlds, 10, 1024, 1 shl 20, keepAll) })
        assertEquals(400 to "invalid_path", inUse { files.copy(root.resolve("world/datapacks"), root.resolve("world/datapacks/inner"), false, worlds, 10, 1024, 1 shl 20, keepAll) })

        Files.createSymbolicLink(root.resolve("world/datapacks/pack/link.json"), root.resolve("world/datapacks/pack/pack.mcmeta"))
        assertEquals(400 to "link_not_copied", inUse { files.copy(root.resolve("world/datapacks/pack"), root.resolve("pack4"), false, worlds, 10, 1024, 1 shl 20, keepAll) })
        assertFalse(Files.exists(root.resolve("pack4")))
        assertTrue(Files.list(root.resolve("world/datapacks")).use { s -> s.toList() }.none { it.fileName.toString().endsWith(".tmp") })
    }

    @Test
    fun `a folder holding anything closed or a program needs more than a plain write`() {
        val hiding = ServerFiles(root, own, own.resolve("backups")) { listOf("*.secret") }
        root.resolve("plugins/Foo").createDirectories().resolve("key.secret").writeText("x")
        root.resolve("plugins/Foo/config.yml").writeText("a: 1")
        assertEquals(403 to "file_denied", inUse { hiding.delete(root.resolve("plugins/Foo"), true, worlds, 10, 1024, keepAll) })
        assertEquals(403 to "file_denied", inUse { hiding.copy(root.resolve("plugins/Foo"), root.resolve("Foo"), false, worlds, 10, 1024, 1 shl 20, keepAll) })
        assertEquals(403 to "file_denied", inUse { hiding.move(root.resolve("plugins/Foo"), root.resolve("Foo"), false, worlds, 10, 1024, keepAll) })
        assertTrue(Files.exists(root.resolve("plugins/Foo/key.secret")))

        root.resolve("plugins/Bar").createDirectories().resolve("lib.jar").writeText("x")
        var asked = 0
        val count = { asked++; Unit }
        files.copy(root.resolve("plugins/Bar"), root.resolve("plugins/Baz"), false, worlds, 10, 1024, 1 shl 20, count)
        root.resolve("notes.txt").writeText("echo")
        files.move(root.resolve("notes.txt"), root.resolve("run.sh"), false, worlds, 10, 1024, count)
        files.delete(root.resolve("plugins/Baz"), true, worlds, 10, 1024, count)
        assertEquals(3, asked)
        // The program check comes before anything changes.
        val refuse = { throw ApiException(HttpStatusCode.Forbidden, "missing_scope", "host:execute") }
        assertEquals(403 to "missing_scope", inUse { files.delete(root.resolve("plugins/Bar"), true, worlds, 10, 1024, refuse) })
        assertTrue(Files.exists(root.resolve("plugins/Bar/lib.jar")))

        root.resolve("logs").createDirectories().resolve("latest.log").writeText("x")
        assertEquals(403, status { files.delete(root.resolve("logs/latest.log"), false, worlds, 10, 1024, keepAll) })
        assertEquals(403, status { files.move(root.resolve("logs/latest.log"), root.resolve("latest.log"), false, worlds, 10, 1024, keepAll) })
        files.copy(root.resolve("logs/latest.log"), root.resolve("latest.log"), false, worlds, 10, 1024, 1 shl 20, keepAll)
        root.resolve("whitelist.json").writeText("[]")
        assertEquals(403, status { files.delete(root.resolve("whitelist.json"), false, worlds, 10, 1024, keepAll, setOf("whitelist.json")) })
        assertEquals(403, status { files.move(root.resolve("latest.log"), root.resolve("whitelist.json"), true, worlds, 10, 1024, keepAll, setOf("whitelist.json")) })
    }

    @Test
    fun `a write makes the folders on the way only when asked`() {
        assertEquals(400, status { files.write(root.resolve("plugins/New/sub/config.yml"), "a: 1", null, 10) })
        files.write(root.resolve("plugins/New/sub/config.yml"), "a: 1", null, 10, createFolders = true)
        assertEquals("a: 1", root.resolve("plugins/New/sub/config.yml").readText())
        assertEquals(403, status { files.check(root.resolve("logs/x/y.txt"), null, createFolders = true) })
    }

    @Test
    fun `a download counts files and bytes before it sends, and links out stay out`() {
        for (name in listOf("a.txt", "b.txt", "c.txt")) root.resolve("pack/$name").also { it.parent.createDirectories() }.writeText("12345")
        val outside = Files.createTempDirectory("outside").resolve("secret.txt").apply { writeText("secret") }
        Files.createSymbolicLink(root.resolve("pack/link.txt"), outside)
        val pack = files.pack(listOf(root.resolve("pack")), null, 1_000)
        assertEquals(listOf("pack", "pack/a.txt", "pack/b.txt", "pack/c.txt"), pack.entries.map { it.name })
        assertEquals(15, pack.bytes)
        val many = assertFailsWith<ApiException> { files.pack(listOf(root.resolve("pack")), null, 1_000, maxFiles = 2) }
        assertEquals(HttpStatusCode.PayloadTooLarge, many.status)
        assertContains(many.message, "more than 2 files")
        assertEquals(413, status { files.pack(listOf(root.resolve("pack")), Glob("*.txt"), 14) })
        assertEquals(listOf("pack/b.txt"), files.pack(listOf(root.resolve("pack"), root.resolve("pack/b.txt")), Glob("b.*"), 100).entries.map { it.name })
    }

    private fun zip(vararg entries: Pair<String, String>): Path = Files.createTempFile("upload", ".zip").also { zip ->
        ZipOutputStream(Files.newOutputStream(zip)).use { out ->
            for ((name, text) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
    }

    private fun extract(
        zip: Path, folder: String, overwrite: Boolean = false, dryRun: Boolean = false, maxBytes: Long = 1_000_000, maxFiles: Int = 100,
        guard: (Path) -> Unit = {},
    ) = files.extract(zip, files.resolve(folder, Access.WRITE), overwrite, true, dryRun, emptyList(), 10, 8_388_608, maxBytes, maxFiles, guard) { _, _ -> }

    @Test
    fun `a zip unpacks whole into a new folder`() {
        val done = extract(zip("pack.mcmeta" to "{}", "data/x/function/a.mcfunction" to "say hi", "data/x/tags/" to ""), "world/datapacks/x")
        assertTrue(done.created)
        assertEquals(2, done.files)
        assertEquals(listOf("world/datapacks/x/data/x/function/a.mcfunction", "world/datapacks/x/pack.mcmeta"), done.paths.sorted())
        assertEquals("say hi", root.resolve("world/datapacks/x/data/x/function/a.mcfunction").readText())
        assertTrue(Files.isDirectory(root.resolve("world/datapacks/x/data/x/tags")))
        // Nothing temporary stays behind.
        assertEquals(listOf("x"), Files.list(root.resolve("world/datapacks")).use { it.toList() }.map { it.fileName.toString() })
    }

    @Test
    fun `zip slip, absolute paths, and drive letters are refused before anything is written`() {
        for (evil in listOf("../evil.txt", "a/../../evil.txt", "/etc/evil.txt", "C:/evil.txt", "a\\..\\..\\evil.txt")) {
            val refused = assertFailsWith<ApiException>(evil) { extract(zip("good.txt" to "ok", evil to "pwned"), "pack") }
            assertEquals("unsafe_entry", refused.code, evil)
            assertFalse(Files.exists(root.resolve("pack")), evil)
            assertFalse(Files.exists(root.resolve("evil.txt")), evil)
        }
    }

    @Test
    fun `a zip can't reach WorldAPI's folder, hidden files, or logs`() {
        assertEquals(403, status { extract(zip("WorldAPI/tokens.yml" to "x"), "plugins") })
        assertEquals(403, status { extract(zip("latest.log" to "x"), "logs") })
        assertFalse(Files.exists(own.resolve("tokens.yml")))
    }

    @Test
    fun `files in the way need overwrite, and the replaced text goes to the backups`() {
        root.resolve("conf").createDirectories().resolve("a.yml").writeText("a: 1")
        val refused = assertFailsWith<ApiException> { extract(zip("a.yml" to "a: 2", "b.yml" to "b: 1"), "conf") }
        assertEquals("file_exists", refused.code)
        assertFalse(Files.exists(root.resolve("conf/b.yml")))
        val done = extract(zip("a.yml" to "a: 2", "b.yml" to "b: 1"), "conf", overwrite = true)
        assertEquals(listOf("conf/a.yml"), done.replaced)
        assertEquals(1, done.backups.size)
        assertEquals("a: 2", root.resolve("conf/a.yml").readText())
        assertEquals("a: 1", Files.readString(own.resolve(done.backups.single())))
    }

    @Test
    fun `a zip over its limits unpacks nothing`() {
        val many = zip(*(1..5).map { "f$it.txt" to "x" }.toTypedArray())
        assertEquals(413, status { extract(many, "many", maxFiles = 4) })
        assertFalse(Files.exists(root.resolve("many")))
        val big = zip("big.txt" to "x".repeat(10_000))
        assertEquals(413, status { extract(big, "big", maxBytes = 1_000) })
        assertFalse(Files.exists(root.resolve("big")))
    }

    @Test
    fun `a dry run checks the zip and writes nothing, and the guard sees every file`() {
        val seen = ArrayList<String>()
        val done = extract(zip("a.txt" to "a", "sub/b.jar" to "b"), "dry", dryRun = true, guard = { seen += files.relative(it) })
        assertEquals(2, done.files)
        assertEquals(listOf("dry/a.txt", "dry/sub/b.jar"), seen)
        assertFalse(Files.exists(root.resolve("dry")))
        val denied = assertFailsWith<ApiException> { extract(zip("a.txt" to "a", "sub/b.jar" to "b"), "dry", guard = { if (files.program(it)) throw ApiException(HttpStatusCode.Forbidden, "missing_scope", "host:execute") }) }
        assertEquals("missing_scope", denied.code)
        assertFalse(Files.exists(root.resolve("dry")))
    }

    @Test
    fun `a body that isn't a zip says so`() {
        val notZip = Files.createTempFile("upload", ".zip").apply { writeText("plain text") }
        assertEquals("invalid_zip", assertFailsWith<ApiException> { extract(notZip, "x") }.code)
    }
}
