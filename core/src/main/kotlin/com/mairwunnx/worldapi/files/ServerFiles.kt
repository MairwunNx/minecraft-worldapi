package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.api.badRequest
import com.mairwunnx.worldapi.api.conflict
import com.mairwunnx.worldapi.api.notFound
import io.ktor.http.HttpStatusCode
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.HexFormat
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.extension
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * The server folder as `/files` sees it: which paths a client may read or write, and the reading
 * and writing itself. Paths are relative to [root] with forward slashes. Nothing outside the root
 * is reachable, a symlink pointing out of it included, and WorldAPI's own folder, which holds the
 * tokens and the database, never is, nor its backups; nor are [alsoOwn], where a platform keeps WorldAPI's
 * files in more than one place, and what the server's owner lists in config.yml `files.hidden` ([hidden]).
 * With [reach], only those folders, relative to the root, and the folders on the way to them are:
 * a singleplayer game's folder holds other worlds and the launcher's files. Everything else reads, binaries
 * aside, and writes as text; [program]s need `host:execute` on top, which the routes check.
 */
class ServerFiles(
    root: Path,
    private val ownFolder: Path,
    private val backups: Path,
    private val alsoOwn: List<Path> = emptyList(),
    private val reach: List<String>? = null,
    private val hidden: () -> List<String> = { emptyList() },
) {
    val root: Path = root.toAbsolutePath().normalize()
    private val realRoot: Path = runCatching { this.root.toRealPath() }.getOrDefault(this.root)

    enum class Access { READ, WRITE }

    @Volatile private var globs: Pair<List<String>, List<Glob>> = emptyList<String>() to emptyList()

    /** [hidden] compiled, again only when config.yml changes it. */
    private fun hiddenGlobs(): List<Glob> {
        val patterns = hidden()
        val cached = globs
        if (cached.first == patterns) return cached.second
        return Glob.all(patterns).also { globs = patterns to it }
    }

    /** Resolves a client's path and checks it may be touched at all. Throws 400 or 403. */
    fun resolve(path: String, access: Access): Path {
        val clean = path.trim().replace('\\', '/').trim('/')
        if (clean.isEmpty()) return root
        if ('\u0000' in clean || clean.split('/').any { it == ".." }) badRequest("path must stay inside the server folder", "invalid_path")
        val resolved = root.resolve(clean).normalize()
        if (!resolved.startsWith(root)) badRequest("path must stay inside the server folder", "invalid_path")
        // The nearest existing ancestor decides where a symlink really leads.
        val existing = generateSequence(resolved) { it.parent }.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) } ?: root
        val real = runCatching { existing.toRealPath() }.getOrElse { existing }
        if (!real.startsWith(realRoot)) forbidden("$clean leads outside the server folder")
        if (denied(resolved) || (real != existing && denied(realRoot.relativize(real).let(root::resolve)))) forbidden("WorldAPI doesn't share $clean")
        return resolved
    }

    fun relative(path: Path): String = root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/')

    /** Whether a path is off limits whatever the access: WorldAPI's folders, the backups, and `files.hidden`. */
    fun denied(path: Path): Boolean {
        val normal = path.toAbsolutePath().normalize()
        if (normal.startsWith(ownFolder.toAbsolutePath().normalize()) || normal.startsWith(backups.toAbsolutePath().normalize())) return true
        if (alsoOwn.any { normal.startsWith(it.toAbsolutePath().normalize()) }) return true
        val parts = root.relativize(normal).map { it.toString() }
        if (reach != null && normal != root && !reached(parts)) return true
        val relative = parts.joinToString("/")
        return relative.isNotEmpty() && hiddenGlobs().any { it.matches(relative) }
    }

    /** Whether a path lies inside one of [reach], or on the way to one. */
    private fun reached(parts: List<String>): Boolean = reach!!.any { allowed ->
        val wanted = allowed.trim('/').split('/')
        parts.size >= wanted.size && parts.take(wanted.size) == wanted || parts.size < wanted.size && wanted.take(parts.size) == parts
    }

    /** Whether a file may be read, or written; folders are always listable unless [denied]. Permissions aside. */
    fun allows(path: Path, access: Access): Boolean = when (access) {
        Access.READ -> !denied(path)
        Access.WRITE -> readOnlyReason(path) == null
    }

    /**
     * Whether a path is a world's player files or lies inside them: `playerdata`, `advancements`, and `stats` next to a
     * level.dat, or `players`, where the game keeps all three since 26.1. They hold where players stand and what they carry,
     * so the routes ask `players:private` for them. Any letter case, for case-insensitive disks; a copy of a world counts too.
     */
    fun playerData(path: Path): Boolean {
        val normal = path.toAbsolutePath().normalize()
        if (normal == root || !normal.startsWith(root)) return false
        var folder = root
        for (part in root.relativize(normal)) {
            if (part.toString().lowercase() in PLAYER_FOLDERS && Files.isRegularFile(folder.resolve("level.dat"))) return true
            folder = folder.resolve(part)
        }
        return false
    }

    /** Whether a file runs as code on the host: writing, moving, or deleting one needs `host:execute`. */
    fun program(path: Path): Boolean = path.name.substringAfterLast('.', "").lowercase() in PROGRAMS

    /** Whether a file looks like a config, for `/server/configs`. */
    fun config(path: Path): Boolean = path.name.substringAfterLast('.', "").lowercase() in CONFIGS

    /** Why a file can't be written, or null when it can; folders and denied paths aside. */
    fun readOnlyReason(path: Path): String? {
        val relative = relative(path)
        return when {
            denied(path) -> "WorldAPI doesn't share it"
            relative.lowercase().let { it == "logs" || it.startsWith("logs/") } -> "Logs are read-only"
            relative.lowercase() in SERVER_OWNED -> "The server keeps it up to date by itself"
            else -> null
        }
    }

    fun requireFile(path: Path, access: Access): Path {
        if (!allows(path, access)) {
            val what = if (access == Access.READ) "read" else "written"
            val why = if (access == Access.WRITE) ": " + (readOnlyReason(path) ?: "").replaceFirstChar { it.lowercase() } else ""
            forbidden("${relative(path)} can't be $what$why")
        }
        if (access == Access.READ && !path.isRegularFile()) notFound("file_not_found", "No file ${relative(path)}")
        return path
    }

    // ---- Reading ----

    /** Numbered lines; [nextOffset] continues where this read stopped, null at the end. [format] is `snbt` for an NBT file read as SNBT. */
    class Read(
        val lines: List<Pair<Int, String>>, val totalLines: Int, val cutLines: Int, val matches: Int?, val nextOffset: Int?, val sha256: String?,
        val format: String? = null,
    )

    /**
     * Reads numbered lines, like an editor would show them:
     * - from line [offset] (1-based), [limit] lines;
     * - or the last [tail] lines;
     * - or with [grep], up to [limit] matching lines from [offset] on, each with [context] lines around it.
     * Lines longer than [maxLineChars] are cut, and the answer stops at about [maxBytes] of text.
     * A gzip log reads as its text, and an NBT file ([Snbt.named], gzipped or not) as SNBT, with [sha256] of its own bytes.
     * The whole file is scanned, so `totalLines` and `matches` count all of it.
     * A grep that runs past [grepNanos] stops with 400 `grep_timeout`.
     */
    fun read(path: Path, offset: Int, limit: Int, tail: Int?, grep: Regex?, context: Int, maxLineChars: Int, maxBytes: Int, grepNanos: Long = GREP_NANOS): Read {
        // Rotated logs read as their text, NBT files as SNBT; any other gzip is a binary like the rest.
        val gzip = path.name.lowercase().endsWith(".log.gz")
        val nbt = !gzip && Snbt.named(path) && binary(path)
        val snbt = if (nbt) nbt(path) else null
        if (!gzip && !nbt) checkText(path)
        val digest = if (gzip || nbt) null else MessageDigest.getInstance("SHA-256")
        val out = ArrayList<Pair<Int, String>>()
        var total = 0
        var cut = 0
        var bytes = 0
        var matches = 0
        var shown = 0
        var next: Int? = null
        var after = 0
        val before = ArrayDeque<Pair<Int, String>>()
        val deadline = System.nanoTime() + grepNanos
        /** Adds a line unless the answer is full; the first line that doesn't fit becomes the next offset. */
        fun take(number: Int, text: String) {
            if (next != null) return
            if (out.isNotEmpty() && bytes + minOf(text.length, maxLineChars) > maxBytes) {
                next = number
                return
            }
            val line = if (text.length > maxLineChars) { cut++; text.take(maxLineChars) + " … [cut]" } else text
            out += number to line
            bytes += line.length + 8
        }
        fun line(text: String) {
            total++
            when {
                tail != null -> {
                    before.addLast(total to text)
                    if (before.size > tail) before.removeFirst()
                }
                grep == null -> when {
                    total < offset -> {}
                    total < offset + limit -> take(total, text)
                    next == null -> next = total
                }
                total < offset -> {}
                grep.containsMatchIn(Timed(text, deadline)) -> {
                    matches++
                    if (shown < limit) {
                        before.forEach { (n, t) -> take(n, t) }
                        take(total, text)
                        shown++
                        after = context
                    } else if (next == null) {
                        next = total
                    }
                    before.clear()
                }
                after > 0 -> {
                    take(total, text)
                    after--
                }
                context > 0 -> {
                    before.addLast(total to text)
                    if (before.size > context) before.removeFirst()
                }
            }
        }
        try {
            if (snbt != null) Snbt.lines(snbt).forEach(::line)
            else open(path, gzip, digest).use { reader -> reader.lineSequence().forEach(::line) }
        } catch (_: TimedOut) {
            grepTimeout()
        }
        if (tail != null) before.forEach { (n, t) -> take(n, t) }
        val sha256 = if (nbt) digest(path).first else digest?.let { HexFormat.of().formatHex(it.digest()) }
        return Read(out, total, cut, if (grep != null) matches else null, next, sha256, if (nbt) "snbt" else null)
    }

    /** An NBT file's root tag: 400 `binary_file` when its bytes aren't NBT, 413 `too_large` past [Snbt.MAX_BYTES] unpacked. */
    private fun nbt(path: Path): Any = try {
        Snbt.read(path)
    } catch (_: Snbt.TooLarge) {
        throw ApiException(
            HttpStatusCode.PayloadTooLarge, "too_large",
            "${relative(path)} holds more than ${size(Snbt.MAX_BYTES)} of NBT unpacked, or a broken length, so it doesn't read as SNBT; download it with GET /files/download",
        )
    } catch (error: Exception) {
        if (error !is java.io.IOException && error !is IllegalArgumentException) throw error
        badRequest("${relative(path)} is binary (${path.fileSize()} bytes) and not NBT the game writes (${error.message ?: error.javaClass.simpleName}), so it doesn't read as lines; download it with GET /files/download", "binary_file")
    }

    private fun open(path: Path, gzip: Boolean, digest: MessageDigest?): BufferedReader {
        var input: InputStream = Files.newInputStream(path)
        if (digest != null) input = java.security.DigestInputStream(input, digest)
        if (gzip) input = GZIPInputStream(input)
        val decoder = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
        return BufferedReader(java.io.InputStreamReader(input, decoder), 64 * 1024)
    }

    /** Whether a file holds a NUL byte in its first 8 KiB, which text never does. */
    fun binary(path: Path): Boolean = Files.newInputStream(path).use { it.readNBytes(8192) }.any { it == 0.toByte() }

    /** Lines are for text; a binary file is refused with its size and where to get it whole. */
    private fun checkText(path: Path) {
        if (binary(path)) badRequest("${relative(path)} is binary (${path.fileSize()} bytes), so it doesn't read as lines; download it with GET /files/download", "binary_file")
    }

    fun text(path: Path): String {
        checkText(path)
        return Files.readString(path, StandardCharsets.UTF_8)
    }

    fun sha256(path: Path): String? = if (path.isRegularFile()) sha256(Files.readAllBytes(path)) else null

    /**
     * A line that gives up once the deadline passes, so a regular expression that backtracks without end
     * (`(.*a){20}$` on a long line) can't hold a thread: the regex engine reads every character through [get].
     */
    private class Timed(private val text: CharSequence, private val deadline: Long) : CharSequence {
        private var reads = 0
        override val length get() = text.length
        override fun get(index: Int): Char {
            if (++reads and 0xFFF == 0 && System.nanoTime() > deadline) throw TimedOut
            return text[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = Timed(text.subSequence(startIndex, endIndex), deadline)
        override fun toString() = text.toString()
    }

    /** A [Timed] line past its deadline. */
    private object TimedOut : RuntimeException(null, null, false, false)

    private fun grepTimeout(): Nothing = badRequest("grep took too long; use a simpler pattern", "grep_timeout")

    // ---- Searching ----

    /** What one search may spend: files seen, bytes read, time, and the largest file it reads. */
    class Budget(val files: Int, val bytes: Long, val nanos: Long, val fileBytes: Long)

    class Found(val path: String, val size: Long, val modified: String, val matches: Int?, val lines: List<FoundLine>?)

    /** A matching line, or with [match] false one of the context lines around it. */
    class FoundLine(val line: Int, val text: String, val match: Boolean)

    /**
     * A search's result: [truncated] says what ran out (`files`, `bytes`, `time`, or `limit`), and then [found] is what was found until then.
     * [skipped] counts files a grep didn't read: binaries, files over the size limit, and gzip that wasn't asked for.
     */
    class Search(val found: List<Found>, val scanned: Int, val skipped: Int, val truncated: String?)

    /**
     * Searches [start], a folder or one file, and everything below it, in the order of the paths by name.
     * Without [grep], it finds the files whose path relative to [start] matches [name], [limit] at most.
     * With [grep], it reads the text files [name] lets through and finds up to [limit] matching lines, each with [context]
     * lines around it, numbered as [read] numbers them; with [filesOnly] it counts each file's matches and [limit] counts files.
     * Binaries, files over [Budget.fileBytes], and gzip don't read, unless gzip is [start] itself or [name] mentions `gz`.
     * [visible] tells, by the path relative to the server folder, whether the client may see a file or folder (logs/ needs logs:read).
     * Folder links aren't followed, so a link can't loop the walk. A regular expression that takes more than [grepNanos]
     * on one file answers 400 `grep_timeout`. Any budget that runs out ends the search with what it found.
     */
    fun search(
        start: Path, name: Glob?, grep: Regex?, context: Int, limit: Int, filesOnly: Boolean, budget: Budget,
        grepNanos: Long = GREP_NANOS, visible: (String) -> Boolean = { true },
    ): Search {
        if (!Files.exists(start)) notFound("file_not_found", "No file or folder ${relative(start)}")
        val deadline = System.nanoTime() + budget.nanos
        val gzipAsked = start.isRegularFile() || name?.pattern?.contains("gz", ignoreCase = true) == true
        val found = ArrayList<Found>()
        var scanned = 0
        var skipped = 0
        var bytes = 0L
        var shown = 0
        var truncated: String? = null

        fun stop(reason: String): Nothing {
            truncated = reason
            throw Full
        }

        fun found(file: Path, matches: Int?, lines: List<FoundLine>?) = Found(
            relative(file), runCatching { file.fileSize() }.getOrDefault(0L),
            runCatching { file.getLastModifiedTime().toInstant().toString() }.getOrDefault(""), matches, lines,
        )

        fun grepFile(file: Path, size: Long) {
            val gzip = file.name.lowercase().endsWith(".gz")
            if (gzip && !gzipAsked || size > budget.fileBytes || !gzip && binary(file)) { skipped++; return }
            if (bytes + size > budget.bytes) stop("bytes")
            bytes += size
            val fileDeadline = minOf(deadline, System.nanoTime() + grepNanos)
            val lines = ArrayList<FoundLine>()
            val before = ArrayDeque<FoundLine>()
            var matches = 0
            var after = 0
            var total = 0
            try {
                open(file, gzip, null).use { reader ->
                    for (text in reader.lineSequence()) {
                        total++
                        if (total and 0xFF == 0 && System.nanoTime() > deadline) {
                            if (matches > 0) found += found(file, matches, if (filesOnly) null else lines)
                            stop("time")
                        }
                        val match = grep!!.find(Timed(text, fileDeadline))
                        if (match != null) {
                            matches++
                            if (filesOnly) continue
                            if (shown == limit) {
                                if (matches > 1) found += found(file, matches - 1, lines)
                                stop("limit")
                            }
                            lines += before
                            before.clear()
                            lines += FoundLine(total, around(text, match.range.first), true)
                            shown++
                            after = context
                        } else if (!filesOnly && after > 0) {
                            lines += FoundLine(total, around(text, 0), false)
                            after--
                        } else if (!filesOnly && context > 0) {
                            before.addLast(FoundLine(total, around(text, 0), false))
                            if (before.size > context) before.removeFirst()
                        }
                    }
                }
            } catch (_: TimedOut) {
                if (System.nanoTime() > deadline) {
                    if (matches > 0) found += found(file, matches, if (filesOnly) null else lines)
                    stop("time")
                }
                grepTimeout()
            } catch (_: java.io.IOException) {
                skipped++
                return
            }
            if (matches > 0) {
                if (filesOnly && found.size == limit) stop("limit")
                found += found(file, matches, if (filesOnly) null else lines)
            }
        }

        fun visit(file: Path, size: Long) {
            if (++scanned > budget.files) { scanned--; stop("files") }
            if (System.nanoTime() > deadline) stop("time")
            if (name != null && !name.matches(if (file == start) file.name else start.relativize(file).toString().replace('\\', '/'))) return
            if (grep != null) return grepFile(file, size)
            if (found.size == limit) stop("limit")
            found += found(file, null, null)
        }

        fun walk(dir: Path) {
            val inside = try {
                Files.list(dir).use { it.toList() }
            } catch (_: java.io.IOException) {
                return
            }
            val sorted = inside.filter { !denied(it) && linkStaysInside(it) && visible(relative(it)) }
                .sortedWith(compareBy<Path>({ it.name.lowercase() }, { it.name }))
            for (path in sorted) {
                if (Files.isSymbolicLink(path) && path.isDirectory()) continue
                if (path.isDirectory()) walk(path)
                else if (path.isRegularFile()) visit(path, runCatching { path.fileSize() }.getOrDefault(0L))
            }
        }

        try {
            if (start.isRegularFile()) visit(start, start.fileSize()) else walk(start)
        } catch (_: Full) {
        }
        return Search(found, scanned, skipped, truncated)
    }

    /** A line of at most [SEARCH_LINE_CHARS], cut around the match at [at] when it's longer, with `…` where text was left out. */
    private fun around(text: String, at: Int): String {
        if (text.length <= SEARCH_LINE_CHARS) return text
        val from = (at - SEARCH_LINE_CHARS / 4).coerceIn(0, text.length - SEARCH_LINE_CHARS)
        val to = from + SEARCH_LINE_CHARS
        return (if (from > 0) "…" else "") + text.substring(from, to) + (if (to < text.length) "…" else "")
    }

    // ---- Writing ----

    class Written(val sha256: String, val size: Long, val backup: String?, val created: Boolean)

    /**
     * Replaces a file with [content] after checking [expectedSha256] against what is there now.
     * The previous version goes to the backups folder first, the last [keep] per file, and the new
     * one is written to a temporary file and moved into place, so a crash never leaves half a file.
     */
    @Synchronized
    fun write(path: Path, content: String, expectedSha256: String?, keep: Int, createFolders: Boolean = false): Written {
        val created = check(path, expectedSha256, createFolders)
        if (created && createFolders) mkdir(path.parent)
        val backup = if (created) null else backup(path, keep)
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        val temporary = path.resolveSibling(".${path.name}.worldapi.tmp")
        Files.write(temporary, bytes)
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
        return Written(sha256(bytes), bytes.size.toLong(), backup?.let { backups.parent.relativize(it).toString().replace('\\', '/') }, created)
    }

    /**
     * Checks that a write of [path] could go ahead, writing nothing: the file is still as the client read it
     * ([expectedSha256]), and a new file's folder exists, or with [createFolders] could be made. Answers whether the write would create the file.
     */
    fun check(path: Path, expectedSha256: String?, createFolders: Boolean = false): Boolean {
        val current = sha256(path)
        if (expectedSha256 != null && !expectedSha256.equals(current ?: "", ignoreCase = true)) {
            conflict("file_changed", "${relative(path)} changed since you read it (sha256 ${current ?: "none: the file doesn't exist"}); read it again")
        }
        val created = current == null
        if (created && !path.parent.isDirectory()) {
            if (!createFolders) badRequest("The folder ${relative(path.parent)} doesn't exist; send createFolders: true to make it", "folder_not_found")
            generateSequence(path.parent) { it.parent }.takeWhile { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }.firstOrNull { readOnlyReason(it) != null }
                ?.let { forbidden("${relative(it)} can't be made: ${readOnlyReason(it)!!.replaceFirstChar(Char::lowercase)}") }
            generateSequence(path.parent) { it.parent }.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }?.takeIf { !it.isDirectory() }
                ?.let { conflict("file_exists", "${relative(it)} is a file, so no folder can go there") }
        }
        return created
    }

    /** Keeps the current version in the backups folder, for a file the server rewrites itself. */
    @Synchronized
    fun keepBackup(path: Path, keep: Int): String? =
        if (path.isRegularFile()) backups.parent.relativize(backup(path, keep)).toString().replace('\\', '/') else null

    private fun backup(path: Path, keep: Int): Path {
        val folder = backups.resolve(relative(path))
        Files.createDirectories(folder)
        val target = folder.resolve(STAMP.format(Instant.now()) + "." + path.extension)
        Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING)
        Files.list(folder).use { stream -> stream.toList() }.sortedByDescending { it.name }.drop(keep).forEach { Files.deleteIfExists(it) }
        return target
    }

    // ---- Moving, copying, deleting, and making folders ----

    /**
     * What one operation did: files and folders it touched, their bytes, and with [backup] where the text of a deleted
     * or replaced file went. [permanent] says something went for good: a folder, a binary, or a file over the backup limit.
     */
    class Done(val files: Int, val folders: Int, val bytes: Long, val backup: String?, val permanent: Boolean, val created: Boolean = true)

    /**
     * What may never be deleted, moved, or replaced while the server runs, and why: the server folder, a loaded world and
     * the folders holding one, a world's `session.lock`, and the folders of plugins, mods, configs, and libraries as a whole.
     * [worlds] are the loaded worlds' folders.
     */
    fun inUse(path: Path, worlds: List<Path>): String? {
        val normal = path.toAbsolutePath().normalize()
        if (normal == root) return "it's the server folder"
        val real = realOrNormal(normal)
        worlds.map(::realOrNormal).firstOrNull { it.startsWith(real) }?.let { world ->
            return if (world == real) "the server has this world loaded" else "it holds ${relative(world).ifEmpty { world.name }}, a world the server has loaded"
        }
        if (normal.name.equals("session.lock", ignoreCase = true)) return "it's a world's lock file, which the running server holds"
        PROTECTED[relative(normal).lowercase()]?.let { return it }
        return null
    }

    private fun realOrNormal(path: Path): Path = runCatching { path.toRealPath() }.getOrElse { path.toAbsolutePath().normalize() }

    private fun requireFree(path: Path, worlds: List<Path>) {
        inUse(path, worlds)?.let { conflict("in_use", "${relative(path).ifEmpty { "The server folder" }} can't be deleted, moved, or replaced: $it") }
    }

    /** Makes [folder] and every folder on the way to it; each new one must be writable. Answers whether it made [folder]. */
    @Synchronized
    fun mkdir(folder: Path): Done {
        if (Files.isDirectory(folder)) return Done(0, 0, 0, null, false, created = false)
        val missing = generateSequence(folder) { it.parent }.takeWhile { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }.toList().asReversed()
        missing.firstOrNull { readOnlyReason(it) != null }?.let { forbidden("${relative(it)} can't be made: ${readOnlyReason(it)!!.replaceFirstChar(Char::lowercase)}") }
        val blocker = generateSequence(folder) { it.parent }.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        if (blocker != null && !blocker.isDirectory()) conflict("file_exists", "${relative(blocker)} is a file, so no folder can go there")
        missing.forEach { Files.createDirectory(it) }
        return Done(0, missing.size, 0, null, false)
    }

    /**
     * Deletes a file, or with [recursive] a folder and everything inside. A text file up to [maxBackupBytes] goes to the
     * backups first, the last [keep] per file; a folder or a binary goes for good. [program] runs before anything happens
     * when a program would go, to check host:execute.
     */
    @Synchronized
    fun delete(path: Path, recursive: Boolean, worlds: List<Path>, keep: Int, maxBackupBytes: Long, program: () -> Unit, lists: Set<String> = emptySet()): Done {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) notFound("file_not_found", "No file or folder ${relative(path)}")
        requireFree(path, worlds)
        val folder = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
        if (folder && !recursive) badRequest("${relative(path)} is a folder; send recursive: true to delete it and everything inside", "folder_not_empty")
        val entries = contents(path)
        entries.forEach { checkMovable(it, lists) }
        if (entries.any { !it.isDirectory() && program(it) }) program()
        if (!folder) {
            val size = runCatching { Files.size(path) }.getOrDefault(0L)
            val backup = if (!Files.isSymbolicLink(path) && size <= maxBackupBytes && !binary(path)) backup(path, keep) else null
            Files.delete(path)
            return Done(1, 0, size, backup?.let { backups.parent.relativize(it).toString().replace('\\', '/') }, backup == null)
        }
        var files = 0
        var folders = 0
        var bytes = 0L
        entries.asReversed().forEach {
            if (Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS)) folders++ else { files++; bytes += runCatching { Files.size(it) }.getOrDefault(0L) }
            Files.delete(it)
        }
        return Done(files, folders, bytes, null, true)
    }

    /**
     * Moves or renames [from] to [to], a file or a folder with everything inside. [to] is the new path itself, not a folder
     * to move into. With [overwrite], a file at [to] is replaced, its text kept in the backups as [delete] would; a folder
     * never is. A folder that can't be renamed in one step, as across disks, is copied and then deleted.
     */
    @Synchronized
    fun move(from: Path, to: Path, overwrite: Boolean, worlds: List<Path>, keep: Int, maxBackupBytes: Long, program: () -> Unit, lists: Set<String> = emptySet()): Done {
        if (!Files.exists(from, LinkOption.NOFOLLOW_LINKS)) notFound("file_not_found", "No file or folder ${relative(from)}")
        requireFree(from, worlds)
        if (to.startsWith(from) && to != from) badRequest("${relative(from)} can't move into itself", "invalid_path")
        val sameFile = Files.exists(to, LinkOption.NOFOLLOW_LINKS) && runCatching { Files.isSameFile(from, to) }.getOrDefault(false)
        if (to == from || sameFile && from.name == to.name) badRequest("${relative(from)} is already there", "invalid_path")
        val entries = contents(from)
        entries.forEach { checkMovable(it, lists); checkTarget(to.resolve(from.relativize(it).toString()).normalize(), lists) }
        if (entries.any { !it.isDirectory() && program(it) } || !from.isDirectory() && program(to)) program()
        // A new name in another letter case, on a disk that ignores case, is the same file: only its name changes.
        val replaced = if (sameFile) null else replaceable(to, overwrite, worlds, keep, maxBackupBytes)
        requireParent(to)
        val counted = count(entries)
        try {
            if (sameFile) {
                // Java treats a rename to the same file as done already: go through a temporary name.
                val temporary = from.resolveSibling(".${from.name}.worldapi.tmp")
                Files.move(from, temporary)
                Files.move(temporary, to)
            } else {
                Files.move(from, to, *if (overwrite) arrayOf(StandardCopyOption.REPLACE_EXISTING) else emptyArray())
            }
        } catch (_: DirectoryNotEmptyException) {
            // A folder on another disk: copy it beside the target, put it in place, then delete the original.
            copyInto(from, to, entries)
            entries.asReversed().forEach { Files.delete(it) }
        }
        return Done(counted.first, counted.second, counted.third, replaced?.second, replaced?.first ?: false)
    }

    /**
     * Copies [from] to [to], a file or a folder with everything inside, up to [maxBytes] in all, checked before anything
     * is copied. The copy is made beside [to] and put in place at once, so a failure leaves nothing half copied.
     * [overwrite] replaces a file as [move] does. Links aren't copied, and nothing [denied] or a program without [program]'s
     * permission is either: the whole copy is refused.
     */
    @Synchronized
    fun copy(from: Path, to: Path, overwrite: Boolean, worlds: List<Path>, keep: Int, maxBackupBytes: Long, maxBytes: Long, program: () -> Unit, lists: Set<String> = emptySet()): Done {
        if (!Files.exists(from, LinkOption.NOFOLLOW_LINKS)) notFound("file_not_found", "No file or folder ${relative(from)}")
        if (to.startsWith(from)) badRequest("${relative(from)} can't be copied into itself", "invalid_path")
        val entries = contents(from)
        entries.forEach { entry ->
            if (Files.isSymbolicLink(entry)) badRequest("${relative(entry)} is a link, which WorldAPI doesn't copy", "link_not_copied")
            checkTarget(to.resolve(from.relativize(entry).toString()).normalize(), lists)
        }
        val counted = count(entries)
        if (counted.third > maxBytes) badRequest("${relative(from)} holds ${counted.third} bytes; one copy may take limits.maxCopyBytes, $maxBytes", "too_large")
        if (entries.any { !it.isDirectory() && program(it) } || !from.isDirectory() && program(to)) program()
        val replaced = replaceable(to, overwrite, worlds, keep, maxBackupBytes)
        requireParent(to)
        copyInto(from, to, entries)
        return Done(counted.first, counted.second, counted.third, replaced?.second, replaced?.first ?: false)
    }

    /** [path] and everything inside it, a folder before what it holds; links aren't followed. Refused when anything inside is [denied]. */
    private fun contents(path: Path): List<Path> {
        val all = Files.walk(path).use { it.toList() }
        val denied = all.count { denied(it) || Files.isSymbolicLink(it) && !linkStaysInside(it) }
        if (denied > 0) forbidden("${relative(path)} holds $denied ${if (denied == 1) "file" else "files"} WorldAPI doesn't share, so it can't be moved, copied, or deleted as a whole")
        return all
    }

    /** A file a move or a delete takes away must be writable, and not one of the lists the server keeps in memory. */
    private fun checkMovable(path: Path, lists: Set<String>) {
        readOnlyReason(path)?.let { forbidden("${relative(path)} can't be moved or deleted: ${it.replaceFirstChar(Char::lowercase)}") }
        if (relative(path).lowercase() in lists) forbidden("${relative(path)} is a list the server keeps in memory and saves over any change; edit it with /files/write")
    }

    /** Where a move or a copy writes must be writable too, for each file it would make. */
    private fun checkTarget(path: Path, lists: Set<String>) {
        readOnlyReason(path)?.let { forbidden("${relative(path)} can't be written: ${it.replaceFirstChar(Char::lowercase)}") }
        if (relative(path).lowercase() in lists) forbidden("${relative(path)} is a list the server keeps in memory; write it with /files/write")
    }

    /**
     * Makes room at [to] for a move or a copy: nothing there is fine; a file goes with [overwrite], its text to the backups
     * when it's small enough. Answers whether something went for good, and the backup, or null when nothing was there.
     */
    private fun replaceable(to: Path, overwrite: Boolean, worlds: List<Path>, keep: Int, maxBackupBytes: Long): Pair<Boolean, String?>? {
        if (!Files.exists(to, LinkOption.NOFOLLOW_LINKS)) return null
        requireFree(to, worlds)
        if (Files.isDirectory(to, LinkOption.NOFOLLOW_LINKS)) conflict("file_exists", "${relative(to)} is a folder already; pick a new path, or delete it first")
        if (!overwrite) conflict("file_exists", "${relative(to)} exists; send overwrite: true to replace it")
        val backup = if (!Files.isSymbolicLink(to) && Files.size(to) <= maxBackupBytes && !binary(to)) backup(to, keep) else null
        Files.delete(to)
        return (backup == null) to backup?.let { backups.parent.relativize(it).toString().replace('\\', '/') }
    }

    private fun requireParent(to: Path) {
        if (!to.parent.isDirectory()) notFound("folder_not_found", "The folder ${relative(to.parent)} doesn't exist; make it with a mkdir operation first")
    }

    /** Files, folders, and bytes among [entries]. */
    private fun count(entries: List<Path>): Triple<Int, Int, Long> {
        var files = 0
        var folders = 0
        var bytes = 0L
        entries.forEach {
            if (Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS)) folders++ else { files++; bytes += runCatching { Files.size(it) }.getOrDefault(0L) }
        }
        return Triple(files, folders, bytes)
    }

    /** Copies [entries], [from] and what it holds, beside [to] under a temporary name, then moves the copy into place. */
    private fun copyInto(from: Path, to: Path, entries: List<Path>) {
        val temporary = to.resolveSibling(".${to.name}.worldapi.tmp")
        deleteTree(temporary)
        try {
            for (entry in entries) {
                val target = temporary.resolve(from.relativize(entry).toString())
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) Files.createDirectories(target)
                else Files.copy(entry, target, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
            }
            try {
                Files.move(temporary, to, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, to)
            }
        } catch (error: Exception) {
            runCatching { deleteTree(temporary) }
            throw error
        }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { it.toList() }.asReversed().forEach { Files.deleteIfExists(it) }
    }

    // ---- Uploading ----

    /** A file received whole: its SHA-256, its size, and its bytes when it's small enough to look at as text. */
    class Received(val sha256: String, val size: Long, val head: ByteArray?)

    /** What [place] or [extract] did. [replaced] lists files that were there before, [backups] where the text of those went. */
    class Placed(val files: Int, val folders: Int, val bytes: Long, val created: Boolean, val replaced: List<String>, val backups: List<String>, val paths: List<String>)

    /** A temporary file's name beside [path], unique per call, so two uploads to one place never share it. */
    fun temporary(path: Path, suffix: String = "upload"): Path =
        path.resolveSibling(".${path.name}.${UUID.randomUUID().toString().take(8)}.worldapi.$suffix")

    /** Where a zip waits while WorldAPI checks it, inside its own folder, so a dry run leaves nothing in the server folder. */
    fun spoolFolder(): Path = backups.parent.resolve("cache/uploads").also { Files.createDirectories(it) }

    /**
     * Puts the received file [from] at [to] in one step, replacing what's there: a binary file goes without a copy.
     * Checks [expectedSha256] against the file there now, again under the lock, as [write] does.
     */
    @Synchronized
    fun place(from: Path, to: Path, expectedSha256: String?, createFolders: Boolean, worlds: List<Path>): Placed {
        val created = check(to, expectedSha256, createFolders)
        if (!created) requireFree(to, worlds)
        if (created && createFolders) mkdir(to.parent)
        val size = Files.size(from)
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
        return Placed(1, 0, size, created, if (created) emptyList() else listOf(relative(to)), emptyList(), listOf(relative(to)))
    }

    /** One file of a zip and where it goes. */
    private class Unpacked(val entry: ZipEntry, val target: Path)

    /**
     * Unpacks [zip] into [folder], made when missing (with the folders on the way when [createFolders]). Every entry is checked
     * before anything is written: its path must stay inside [folder] (no `..`, no absolute path, no drive letter: zip slip),
     * be writable as any write's path is, and pass [guard], which the routes use for permissions; a file there already needs
     * [overwrite], a folder in the way never goes. At most [maxFiles] files and [maxBytes] unpacked, counted as they come out
     * too, since a zip may claim sizes it doesn't keep. The files unpack beside [folder] first: a new folder then appears in one
     * step, and in one that exists each file replaces its old version at once, the text of a replaced one up to [maxBackupBytes]
     * going to the backups. [text] sees each config of up to [maxBackupBytes] before anything is written, to check its syntax.
     * A dry run checks it all and writes nothing.
     */
    @Synchronized
    fun extract(
        zip: Path, folder: Path, overwrite: Boolean, createFolders: Boolean, dryRun: Boolean, worlds: List<Path>,
        keep: Int, maxBackupBytes: Long, maxBytes: Long, maxFiles: Int, guard: (Path) -> Unit, text: (Path, String) -> Unit,
    ): Placed {
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(folder)) conflict("file_exists", "${relative(folder)} is a file; extract unpacks into a folder")
        readOnlyReason(folder)?.let { forbidden("${relative(folder)} can't be written: ${it.replaceFirstChar(Char::lowercase)}") }
        val made = !Files.isDirectory(folder)
        if (made && !folder.parent.isDirectory()) {
            if (!createFolders) badRequest("The folder ${relative(folder.parent)} doesn't exist; send createFolders=true to make it", "folder_not_found")
            generateSequence(folder.parent) { it.parent }.takeWhile { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }.firstOrNull { readOnlyReason(it) != null }
                ?.let { forbidden("${relative(it)} can't be made: ${readOnlyReason(it)!!.replaceFirstChar(Char::lowercase)}") }
            generateSequence(folder.parent) { it.parent }.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }?.takeIf { !it.isDirectory() }
                ?.let { conflict("file_exists", "${relative(it)} is a file, so no folder can go there") }
        }
        val archive = try {
            ZipFile(zip.toFile())
        } catch (_: ZipException) {
            badRequest("The body isn't a zip archive, so it can't be extracted", "invalid_zip")
        }
        archive.use {
            val files = ArrayList<Unpacked>()
            val folders = LinkedHashSet<Path>()
            val seen = HashSet<Path>()
            var declared = 0L
            for (entry in archive.entries()) {
                val name = entry.name.replace('\\', '/')
                val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
                // macOS adds these to every zip it makes; they're no part of what was packed.
                if (parts.firstOrNull() == "__MACOSX" || parts.lastOrNull() == ".DS_Store") continue
                if (name.startsWith("/") || '\u0000' in name || parts.any { it == ".." } || parts.firstOrNull()?.matches(DRIVE) == true) {
                    badRequest("The zip's entry ${entry.name} would land outside ${relative(folder).ifEmpty { "the server folder" }}; nothing was extracted", "unsafe_entry")
                }
                if (parts.isEmpty()) continue
                val target = folder.resolve(parts.joinToString("/")).normalize()
                if (!target.startsWith(folder) || target == folder) badRequest("The zip's entry ${entry.name} would land outside ${relative(folder)}; nothing was extracted", "unsafe_entry")
                // The same checks as any write: links out of the server folder, WorldAPI's own folders, files.hidden.
                resolve(relative(target), Access.WRITE)
                readOnlyReason(target)?.let { forbidden("The zip's entry ${entry.name} can't be written to ${relative(target)}: ${it.replaceFirstChar(Char::lowercase)}") }
                if (!seen.add(target)) badRequest("The zip holds ${entry.name} twice", "invalid_zip")
                generateSequence(target.parent) { it.parent }.takeWhile { it != folder }.forEach { folders.add(it) }
                if (entry.isDirectory) { folders.add(target); continue }
                guard(target)
                files += Unpacked(entry, target)
                if (files.size > maxFiles) throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large", "The zip holds more than $maxFiles files (limits.maxExtractFiles)")
                if (entry.size > 0) declared += entry.size
                if (declared > maxBytes) throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large", "The zip unpacks to more than ${size(maxBytes)} (limits.maxExtractBytes)")
            }
            if (files.isEmpty()) badRequest("The zip holds no files", "invalid_zip")
            files.firstOrNull { it.target in folders }?.let { badRequest("The zip holds ${it.entry.name} as a file and a folder", "invalid_zip") }
            val existing = files.filter { Files.exists(it.target, LinkOption.NOFOLLOW_LINKS) }
            existing.firstOrNull { Files.isDirectory(it.target, LinkOption.NOFOLLOW_LINKS) }?.let { conflict("file_exists", "${relative(it.target)} is a folder already, so the zip's file can't go there") }
            folders.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(it) }?.let { conflict("file_exists", "${relative(it)} is a file, so the zip's folder can't go there") }
            existing.forEach { requireFree(it.target, worlds) }
            if (existing.isNotEmpty() && !overwrite) {
                val names = existing.take(5).joinToString { relative(it.target) } + if (existing.size > 5) " and ${existing.size - 5} more" else ""
                conflict("file_exists", "${existing.size} of the zip's files exist already ($names); send overwrite=true to replace them")
            }
            for (file in files) {
                if (Syntax.format(file.target.name) == null || file.entry.size !in 0..maxBackupBytes) continue
                val bytes = archive.getInputStream(file.entry).use { it.readNBytes(maxBackupBytes.toInt() + 1) }
                text(file.target, String(bytes, StandardCharsets.UTF_8))
            }
            val replaced = existing.map { relative(it.target) }
            val paths = files.map { relative(it.target) }
            if (dryRun) return Placed(files.size, folders.count { !Files.isDirectory(it) } + if (made) 1 else 0, declared, made, replaced, emptyList(), paths)
            if (made) mkdir(folder.parent)
            val staging = temporary(folder, "tmp")
            var bytes = 0L
            try {
                Files.createDirectories(staging)
                val buffer = ByteArray(65_536)
                for (file in files) {
                    val target = staging.resolve(folder.relativize(file.target).toString())
                    Files.createDirectories(target.parent)
                    archive.getInputStream(file.entry).use { input ->
                        Files.newOutputStream(target).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                bytes += read
                                if (bytes > maxBytes) throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large", "The zip unpacks to more than ${size(maxBytes)} (limits.maxExtractBytes); nothing was extracted")
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    file.entry.lastModifiedTime?.let { runCatching { Files.setLastModifiedTime(target, it) } }
                }
                folders.forEach { Files.createDirectories(staging.resolve(folder.relativize(it).toString())) }
                if (made) {
                    try {
                        Files.move(staging, folder, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(staging, folder)
                    }
                    return Placed(files.size, folders.size + 1, bytes, true, emptyList(), emptyList(), paths)
                }
                var madeFolders = 0
                folders.sortedBy { it.nameCount }.forEach { if (!Files.isDirectory(it)) { Files.createDirectories(it); madeFolders++ } }
                val kept = ArrayList<String>()
                for (file in files) {
                    val target = file.target
                    if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.size(target) <= maxBackupBytes && !binary(target)) {
                        kept += backups.parent.relativize(backup(target, keep)).toString().replace('\\', '/')
                    }
                    val staged = staging.resolve(folder.relativize(target).toString())
                    try {
                        Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                return Placed(files.size, madeFolders, bytes, false, replaced, kept, paths)
            } finally {
                runCatching { deleteTree(staging) }
            }
        }
    }

    // ---- Downloading ----

    /** A file or folder bound for an archive, by [name] relative to the server folder. */
    class Packed(val path: Path, val name: String, val directory: Boolean, val size: Long, val modified: FileTime)

    class Pack(val entries: List<Packed>, val files: Int, val bytes: Long)

    /**
     * What a download of [starts] holds: each file, and each folder when there's no [name] filter, so empty ones come too,
     * named relative to the server folder, each once however the starts overlap. [name] keeps the files matching a glob
     * relative to the start they lie in. What's [denied], links out of the server folder, and what [visible] refuses
     * (logs/ without logs:read) stay out; folder links aren't followed. More than [maxBytes] or [maxFiles] answers
     * 413 `too_large` before anything is sent.
     */
    fun pack(starts: List<Path>, name: Glob?, maxBytes: Long, maxFiles: Int = DOWNLOAD_FILES, visible: (String) -> Boolean = { true }): Pack {
        val seen = HashSet<String>()
        val entries = ArrayList<Packed>()
        var files = 0
        var bytes = 0L

        fun tooLarge(what: String): Nothing = throw ApiException(
            HttpStatusCode.PayloadTooLarge, "too_large",
            "$what; one download takes up to ${size(maxBytes)} (limits.maxDownloadBytes) and $maxFiles files. Narrow path, or pick files with name",
        )

        fun add(path: Path, directory: Boolean) {
            val relative = relative(path)
            if (relative.isEmpty() || !seen.add(relative)) return
            val attributes = runCatching { Files.readAttributes(path, BasicFileAttributes::class.java) }.getOrNull() ?: return
            if (!directory) {
                files++
                bytes += attributes.size()
                if (files > maxFiles) tooLarge("${starts.joinToString { relative(it).ifEmpty { "The server folder" } }} holds more than $maxFiles files")
            }
            entries += Packed(path, relative, directory, if (directory) 0 else attributes.size(), attributes.lastModifiedTime())
        }

        fun matches(start: Path, file: Path) = name == null || name.matches(if (file == start) file.name else start.relativize(file).toString().replace('\\', '/'))

        fun walk(dir: Path, start: Path) {
            val inside = try {
                Files.list(dir).use { it.toList() }
            } catch (_: java.io.IOException) {
                return
            }
            val sorted = inside.filter { !denied(it) && linkStaysInside(it) && visible(relative(it)) }
                .sortedWith(compareBy<Path>({ it.name.lowercase() }, { it.name }))
            for (path in sorted) {
                if (Files.isSymbolicLink(path) && path.isDirectory()) continue
                if (path.isDirectory()) {
                    if (name == null) add(path, true)
                    walk(path, start)
                } else if (path.isRegularFile() && matches(start, path)) add(path, false)
            }
        }

        for (start in starts) {
            if (!Files.exists(start)) notFound("file_not_found", "No file or folder ${relative(start)}")
            if (start.isRegularFile()) {
                if (matches(start, start)) add(start, false)
            } else {
                if (name == null) add(start, true)
                walk(start, start)
            }
        }
        if (bytes > maxBytes) tooLarge("That's ${size(bytes)} in $files ${if (files == 1) "file" else "files"}")
        return Pack(entries, files, bytes)
    }

    /**
     * Writes [pack] to [out] as a zip as it reads, never a whole file in memory. Entries keep their modification times;
     * what's compressed already goes in without another pass. A file gone since [pack] stays out.
     */
    fun zip(pack: Pack, out: OutputStream) {
        val zip = ZipOutputStream(BufferedOutputStream(out, 65_536))
        for (entry in pack.entries) {
            if (entry.directory) {
                zip.putNextEntry(ZipEntry(entry.name + "/").apply { lastModifiedTime = entry.modified })
                zip.closeEntry()
                continue
            }
            val input = try {
                Files.newInputStream(entry.path)
            } catch (_: java.io.IOException) {
                continue
            }
            input.use {
                val packed = entry.name.substringAfterLast('.', "").lowercase() in COMPRESSED
                zip.setLevel(if (packed) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry(entry.name).apply { lastModifiedTime = entry.modified })
                it.transferTo(zip)
                zip.closeEntry()
            }
        }
        zip.finish()
        zip.flush()
    }

    /** A file's SHA-256 in hex and its size, read in pieces. */
    fun digest(path: Path): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65_536)
        var size = 0L
        Files.newInputStream(path).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                size += read
            }
        }
        return HexFormat.of().formatHex(digest.digest()) to size
    }

    // ---- Listing ----

    /**
     * What a folder too big to open holds, walked within a time limit: the files, the folders, their size,
     * and the most common extensions. With [sizeAtLeast] the walk ran out of time, so every number is a lower bound.
     */
    class Summary(val files: Int, val folders: Int, val size: Long, val sizeAtLeast: Boolean, val extensions: List<Pair<String, Int>>)

    class Entry(
        val name: String, val path: String, val directory: Boolean, val size: Long?, val modified: String,
        val readable: Boolean, val writable: Boolean, val readOnlyReason: String?,
        val depth: Int = 1, val collapsed: Summary? = null,
    )

    class Listing(val entries: List<Entry>, val nextCursor: String?)

    fun list(folder: Path, max: Int): Pair<List<Entry>, Boolean> = tree(folder, limit = max).let { it.entries to (it.nextCursor != null) }

    /**
     * Lists [folder] and, down to [depth] levels, what's inside, in the order of a walk: each folder, then what it holds,
     * folders before files, by name. A folder below [folder] with more than [collapseAt] entries stays closed and
     * comes with a [Summary] instead. With [pattern], a glob relative to [folder], only matching files show, and only the
     * folders that lead to them. [enter] tells, by the path relative to the server folder, whether the client may see
     * inside a folder (logs/ needs logs:read). Pages hold [limit] entries; [cursor] continues after the previous page's
     * `nextCursor`, so a page never repeats or skips an entry that stays put.
     */
    fun tree(
        folder: Path, depth: Int = 1, pattern: Glob? = null, collapseAt: Int = 50, limit: Int = 200, cursor: String? = null,
        summaryNanos: Long = SUMMARY_NANOS, enter: (String) -> Boolean = { true },
    ): Listing {
        if (!folder.isDirectory()) notFound("folder_not_found", "No folder ${relative(folder)}")
        val after = cursor?.let(::decodeCursor)
        val out = ArrayList<Entry>()
        var last: List<Key>? = null
        var next: String? = null
        val summaries = System.nanoTime() + summaryNanos
        /** Folders a pattern keeps only once something inside matches, from the outermost. */
        val pending = ArrayList<Pair<Entry, List<Key>>>()

        fun add(entry: Entry, key: List<Key>) {
            if (after != null && compare(key, after) <= 0) return
            if (out.size == limit) {
                next = encodeCursor(last!!)
                throw Full
            }
            out += entry
            last = key
        }

        fun show(entry: Entry, key: List<Key>) {
            pending.forEach { (folder, folderKey) -> add(folder, folderKey) }
            pending.clear()
            add(entry, key)
        }

        fun matches(path: Path) = pattern == null || pattern.matches(folder.relativize(path).toString().replace('\\', '/'))

        fun walk(dir: Path, parent: List<Key>, level: Int) {
            for (child in children(dir)) {
                val key = parent + Key(child.directory, child.path.name)
                // A subtree wholly before the cursor was on an earlier page.
                if (after != null && compare(key, after) < 0 && !prefix(key, after)) continue
                if (!child.directory) {
                    if (matches(child.path)) show(entry(child.path, false, level), key)
                    continue
                }
                if (level >= depth || !enter(relative(child.path))) {
                    if (matches(child.path)) show(entry(child.path, true, level), key)
                    continue
                }
                val inside = children(child.path)
                if (inside.size > collapseAt) {
                    val summary = summarize(child.path, inside, enter, pattern != null, ::matches, summaries)
                    if (pattern == null || summary.files > 0 || summary.sizeAtLeast || matches(child.path)) show(entry(child.path, true, level, summary), key)
                    continue
                }
                if (pattern == null) show(entry(child.path, true, level), key) else pending += entry(child.path, true, level) to key
                walk(child.path, key, level + 1)
                pending.removeAll { it.second == key }
            }
        }

        try {
            walk(folder, emptyList(), 1)
        } catch (_: Full) {
        }
        return Listing(out, next)
    }

    private class Child(val path: Path, val directory: Boolean)

    /** A folder's entries a client may see, folders first, by name; links out of the server folder or into what's denied don't count. */
    private fun children(dir: Path): List<Child> {
        val all = try {
            Files.list(dir).use { it.toList() }
        } catch (_: NoSuchFileException) {
            emptyList()
        } catch (_: java.nio.file.AccessDeniedException) {
            emptyList()
        }
        return all.filter { !denied(it) && linkStaysInside(it) }
            .map { Child(it, it.isDirectory()) }
            .sortedWith(compareBy<Child>({ !it.directory }, { it.path.name.lowercase() }, { it.path.name }))
    }

    private fun linkStaysInside(path: Path): Boolean {
        if (!Files.isSymbolicLink(path)) return true
        val real = runCatching { path.toRealPath() }.getOrNull() ?: return false
        return real.startsWith(realRoot) && !denied(root.resolve(realRoot.relativize(real).toString()))
    }

    private fun entry(path: Path, directory: Boolean, depth: Int, summary: Summary? = null) = Entry(
        path.name, relative(path), directory,
        if (directory) null else runCatching { path.fileSize() }.getOrNull(),
        runCatching { path.getLastModifiedTime().toInstant().toString() }.getOrDefault(""),
        directory || allows(path, Access.READ), !directory && allows(path, Access.WRITE),
        if (directory) null else readOnlyReason(path),
        depth, summary,
    )

    /**
     * Walks a folder too big to open until [deadline], or for [SUMMARY_EACH_NANOS] at most, leaving out what the client
     * can't see. With a pattern it counts matching files and the folders holding them. Out of time, it counts what it reached,
     * and at least the folder's own [inside].
     */
    private fun summarize(dir: Path, inside: List<Child>, enter: (String) -> Boolean, patterned: Boolean, matches: (Path) -> Boolean, deadline: Long): Summary {
        val stop = minOf(deadline, System.nanoTime() + SUMMARY_EACH_NANOS)
        var files = 0
        var size = 0L
        val folders = HashSet<Path>()
        val extensions = HashMap<String, Int>()
        var complete = true
        fun count(file: Path, bytes: Long) {
            if (!matches(file)) return
            files++
            size += bytes
            file.name.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() && '.' in file.name.drop(1) }?.let { extensions.merge(it, 1, Int::plus) }
            // With a pattern, a folder counts once something in it matches, as the listing would show it.
            if (patterned) generateSequence(file.parent) { it.parent }.takeWhile { it != dir && it.startsWith(dir) }.forEach { folders.add(it) }
        }
        if (System.nanoTime() >= stop) {
            complete = false
            inside.filterNot { it.directory }.forEach { count(it.path, runCatching { it.path.fileSize() }.getOrDefault(0L)) }
            if (inside.any { it.directory }) inside.filter { it.directory }.forEach { folders.add(it.path) }
        } else {
            Files.walkFileTree(dir, object : java.nio.file.SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(path: Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                    if (System.nanoTime() > stop) { complete = false; return java.nio.file.FileVisitResult.TERMINATE }
                    if (path != dir && (denied(path) || !enter(relative(path)))) return java.nio.file.FileVisitResult.SKIP_SUBTREE
                    if (path != dir && !patterned) folders.add(path)
                    return java.nio.file.FileVisitResult.CONTINUE
                }

                override fun visitFile(path: Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                    if (System.nanoTime() > stop) { complete = false; return java.nio.file.FileVisitResult.TERMINATE }
                    if (!denied(path) && linkStaysInside(path)) count(path, attrs.size())
                    return java.nio.file.FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(path: Path, exc: java.io.IOException) = java.nio.file.FileVisitResult.CONTINUE
            })
            if (!complete && files == 0) inside.filterNot { it.directory }.forEach { count(it.path, runCatching { it.path.fileSize() }.getOrDefault(0L)) }
        }
        if (!complete && folders.isEmpty() && inside.any { it.directory }) inside.filter { it.directory }.forEach { folders.add(it.path) }
        val top = extensions.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(3).map { it.key to it.value }
        return Summary(files, folders.size, size, !complete, top)
    }

    /** One step of the walk's order: folders before files, then the name in any case, then exactly. */
    private data class Key(val directory: Boolean, val name: String)

    private fun compare(a: Key, b: Key): Int = compareValuesBy(a, b, { !it.directory }, { it.name.lowercase() }, { it.name })

    /** The walk's order: a folder comes before what it holds, and siblings in [compare]'s order. */
    private fun compare(a: List<Key>, b: List<Key>): Int {
        for (i in 0 until minOf(a.size, b.size)) compare(a[i], b[i]).let { if (it != 0) return it }
        return a.size.compareTo(b.size)
    }

    private fun prefix(a: List<Key>, of: List<Key>) = a.size <= of.size && a.indices.all { a[it] == of[it] }

    private fun encodeCursor(key: List<Key>): String {
        val text = (if (key.last().directory) "d:" else "f:") + key.joinToString("/") { it.name }
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(StandardCharsets.UTF_8))
    }

    /** The walk's position after an entry: its path below the listed folder, and whether it's a folder. */
    private fun decodeCursor(cursor: String): List<Key> {
        val text = runCatching { String(java.util.Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8) }.getOrNull()
        if (text == null || text.length < 3 || text[1] != ':' || text[0] !in "df") badRequest("cursor isn't one this endpoint gave", "invalid_cursor")
        return text.substring(2).split('/').let { parts -> parts.mapIndexed { i, name -> Key(i < parts.size - 1 || text[0] == 'd', name) } }
    }

    /** Stops the walk once a page is full. */
    private object Full : RuntimeException(null, null, false, false)

    companion object {
        /** The SHA-256 of [bytes] in lowercase hex, as /files/read shows it. */
        fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

        /** What `/server/configs` lists. */
        private val CONFIGS = setOf("yml", "yaml", "json", "json5", "properties", "toml", "conf", "cfg", "ini", "txt", "lang", "mcmeta", "md", "csv", "sk")

        /** Files that run as code: plugins and mods, classes, scripts, and native libraries. */
        val PROGRAMS = setOf("jar", "class", "sh", "bat", "cmd", "ps1", "exe", "so", "dll", "dylib")

        /** Top folders that can't go as a whole while the server runs, and why. */
        private val PROTECTED = mapOf(
            "plugins" to "it holds every plugin and its data",
            "mods" to "it holds every mod",
            "config" to "it holds the server's and the mods' configs",
            "libraries" to "it holds the libraries the server starts with",
        )

        /** A world's folders of player files, next to its level.dat. */
        private val PLAYER_FOLDERS = setOf("playerdata", "advancements", "stats", "players")

        /** Files the server writes by itself; ops, the whitelist, and bans instead go through [ServerLists]. */
        private val SERVER_OWNED = setOf("usercache.json", "version_history.json")

        /** How long the summaries of one listing may walk, all together and each. */
        private const val SUMMARY_NANOS = 5_000_000_000L
        private const val SUMMARY_EACH_NANOS = 1_000_000_000L

        /** How long one grep may search a file. */
        const val GREP_NANOS = 5_000_000_000L

        /** Characters a search shows of one line; a longer one is cut around its match. */
        const val SEARCH_LINE_CHARS = 500

        /** Files one download may hold; walking more would take long and fill memory with paths. */
        const val DOWNLOAD_FILES = 200_000

        /** Formats that compress their own data: deflating them again costs time and saves nothing. */
        private val COMPRESSED = setOf("mca", "mcc", "gz", "zip", "jar", "png", "jpg", "jpeg", "webp", "ogg", "mp3", "xz", "bz2", "zst", "7z", "rar", "lz4")

        /** Bytes for people: 1.5 GiB, 12 MiB, 300 bytes. */
        fun size(bytes: Long): String = when {
            bytes >= 1L shl 30 -> "%.1f GiB".format(java.util.Locale.ROOT, bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> "%.1f MiB".format(java.util.Locale.ROOT, bytes / (1L shl 20).toDouble())
            bytes >= 1L shl 10 -> "%.1f KiB".format(java.util.Locale.ROOT, bytes / (1L shl 10).toDouble())
            else -> "$bytes bytes"
        }

        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)

        /** A Windows drive, as the first part of a zip entry's path. */
        private val DRIVE = Regex("[A-Za-z]:")

        /**
         * Reads [input] to its end into [target] (none for a dry run), at most [maxBytes], and counts its SHA-256 on the way.
         * Keeps the bytes too when there are at most [keep], so a small file can go on as text. Over [maxBytes] it answers 413
         * too_large and deletes what it wrote; [what] names the limit.
         */
        fun receive(input: InputStream, target: Path?, maxBytes: Long, keep: Int, what: String): Received {
            val digest = MessageDigest.getInstance("SHA-256")
            val head = ByteArrayOutputStream()
            var count = 0L
            val buffer = ByteArray(65_536)
            val output = target?.let { Files.newOutputStream(it) }
            try {
                output.use {
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        count += read
                        if (count > maxBytes) throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large", "The file is larger than ${size(maxBytes)} ($what)")
                        digest.update(buffer, 0, read)
                        if (count <= keep) head.write(buffer, 0, read)
                        output?.write(buffer, 0, read)
                    }
                }
            } catch (error: Throwable) {
                target?.let { runCatching { Files.deleteIfExists(it) } }
                throw error
            }
            return Received(HexFormat.of().formatHex(digest.digest()), count, if (count <= keep) head.toByteArray() else null)
        }

        /** [bytes] as text when they are text: valid UTF-8 without a NUL, as /files/read tells text from binaries. Null otherwise. */
        fun text(bytes: ByteArray): String? {
            if (bytes.any { it == 0.toByte() }) return null
            return runCatching {
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
        }

        private fun forbidden(message: String): Nothing = throw ApiException(HttpStatusCode.Forbidden, "file_denied", message)
    }
}
