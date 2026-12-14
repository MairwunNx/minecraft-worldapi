package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.api.badRequest
import com.mairwunnx.worldapi.api.conflict
import com.mairwunnx.worldapi.api.notFound
import io.ktor.http.HttpStatusCode
import java.io.BufferedReader
import java.io.InputStream
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.HexFormat
import java.util.zip.GZIPInputStream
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

    /** Numbered lines; [nextOffset] continues where this read stopped, null at the end. */
    class Read(val lines: List<Pair<Int, String>>, val totalLines: Int, val cutLines: Int, val matches: Int?, val nextOffset: Int?, val sha256: String?)

    /**
     * Reads numbered lines, like an editor would show them:
     * - from line [offset] (1-based), [limit] lines;
     * - or the last [tail] lines;
     * - or with [grep], up to [limit] matching lines from [offset] on, each with [context] lines around it.
     * Lines longer than [maxLineChars] are cut, and the answer stops at about [maxBytes] of text.
     * A gzip file reads as its text. The whole file is scanned, so `totalLines` and `matches` count all of it.
     * A grep that runs past [grepNanos] stops with 400 `grep_timeout`.
     */
    fun read(path: Path, offset: Int, limit: Int, tail: Int?, grep: Regex?, context: Int, maxLineChars: Int, maxBytes: Int, grepNanos: Long = GREP_NANOS): Read {
        // Rotated logs read as their text; any other gzip is a binary like the rest.
        val gzip = path.name.lowercase().endsWith(".log.gz")
        if (!gzip) checkText(path)
        val digest = if (gzip) null else MessageDigest.getInstance("SHA-256")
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
        try {
            open(path, gzip, digest).use { reader ->
                reader.lineSequence().forEach { text ->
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
            }
        } catch (_: TimedOut) {
            grepTimeout()
        }
        if (tail != null) before.forEach { (n, t) -> take(n, t) }
        return Read(out, total, cut, if (grep != null) matches else null, next, digest?.let { HexFormat.of().formatHex(it.digest()) })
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
    fun write(path: Path, content: String, expectedSha256: String?, keep: Int): Written {
        val created = check(path, expectedSha256)
        val backup = if (created) null else backup(path, keep)
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        val temporary = path.resolveSibling(".${path.name}.worldapi.tmp")
        Files.write(temporary, bytes)
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
        return Written(sha256(bytes), bytes.size.toLong(), backup?.let { backups.parent.relativize(it).toString().replace('\\', '/') }, created)
    }

    /**
     * Checks that a write of [path] could go ahead, writing nothing: the file is still as the client read it
     * ([expectedSha256]), and a new file's folder exists. Answers whether the write would create the file.
     */
    fun check(path: Path, expectedSha256: String?): Boolean {
        val current = sha256(path)
        if (expectedSha256 != null && !expectedSha256.equals(current ?: "", ignoreCase = true)) {
            conflict("file_changed", "${relative(path)} changed since you read it (sha256 ${current ?: "none: the file doesn't exist"}); read it again")
        }
        val created = current == null
        if (created && !path.parent.isDirectory()) badRequest("The folder ${relative(path.parent)} doesn't exist", "folder_not_found")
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

        /** Files the server writes by itself; ops, the whitelist, and bans instead go through [ServerLists]. */
        private val SERVER_OWNED = setOf("usercache.json", "version_history.json")

        /** How long the summaries of one listing may walk, all together and each. */
        private const val SUMMARY_NANOS = 5_000_000_000L
        private const val SUMMARY_EACH_NANOS = 1_000_000_000L

        /** How long one grep may search a file. */
        const val GREP_NANOS = 5_000_000_000L

        /** Characters a search shows of one line; a longer one is cut around its match. */
        const val SEARCH_LINE_CHARS = 500

        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)

        private fun forbidden(message: String): Nothing = throw ApiException(HttpStatusCode.Forbidden, "file_denied", message)
    }
}
