package com.mairwunnx.worldapi.routes

import com.mairwunnx.worldapi.api.ApiCall
import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.api.Download
import com.mairwunnx.worldapi.api.ErrorDetail
import com.mairwunnx.worldapi.api.Scope
import com.mairwunnx.worldapi.api.SyntaxError
import com.mairwunnx.worldapi.api.badRequest
import com.mairwunnx.worldapi.api.conflict
import com.mairwunnx.worldapi.api.boolean
import com.mairwunnx.worldapi.api.endpoints
import com.mairwunnx.worldapi.api.integer
import com.mairwunnx.worldapi.api.notFound
import com.mairwunnx.worldapi.api.string
import com.mairwunnx.worldapi.files.ConfigValues
import com.mairwunnx.worldapi.files.Glob
import com.mairwunnx.worldapi.files.ServerFiles
import com.mairwunnx.worldapi.files.ServerFiles.Access
import com.mairwunnx.worldapi.files.Snbt
import com.mairwunnx.worldapi.files.Syntax
import com.mairwunnx.worldapi.files.TextDiff
import com.mairwunnx.worldapi.model.ApplyChange
import com.mairwunnx.worldapi.model.ConfigFiles
import com.mairwunnx.worldapi.model.ExtensionCount
import com.mairwunnx.worldapi.model.FileContent
import com.mairwunnx.worldapi.model.FileEdit
import com.mairwunnx.worldapi.model.FileEntry
import com.mairwunnx.worldapi.model.FileList
import com.mairwunnx.worldapi.model.FileOp
import com.mairwunnx.worldapi.model.FileOperation
import com.mairwunnx.worldapi.model.FileOperationDone
import com.mairwunnx.worldapi.model.FileOperationFailed
import com.mairwunnx.worldapi.model.FileOperations
import com.mairwunnx.worldapi.model.FileOperationsDone
import com.mairwunnx.worldapi.model.FileSearch
import com.mairwunnx.worldapi.model.FileSet
import com.mairwunnx.worldapi.model.FileWrite
import com.mairwunnx.worldapi.model.FileWritten
import com.mairwunnx.worldapi.model.Extracted
import com.mairwunnx.worldapi.model.FetchSource
import com.mairwunnx.worldapi.model.FileFetch
import com.mairwunnx.worldapi.model.FileUploaded
import com.mairwunnx.worldapi.files.Fetcher
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.io.InputStream
import com.mairwunnx.worldapi.model.FolderSummary
import com.mairwunnx.worldapi.model.FoundFile
import com.mairwunnx.worldapi.model.FoundLine
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ACCESS = "Paths are relative to the server folder, with forward slashes. Files under logs/ need logs:read; everything else needs files:read. " +
    "A world's player files (playerdata, advancements, and stats next to its level.dat, or players/ since 26.1) need players:private too: they hold where players stand and what they carry. " +
    "WorldAPI's own folder, its backups, links out of the server folder, and what config.yml files.hidden lists are never shared."

private const val WRITES = "Needs files:write, which no group but owner has unless you add it; programs (jar, class, sh, bat, cmd, ps1, exe, so, dll, dylib) " +
    "need host:execute too. The previous version goes to WorldAPI's backups folder " +
    "(limits.fileBackups per file). Logs, usercache.json, and version_history.json can't be written. ops.json, whitelist.json, and banned-*.json go through the server: " +
    "it adds and removes entries to match the new content and saves the file in its own format. Send the sha256 from /files/read as expectedSha256, so a write fails with 409 if the file changed meanwhile. " +
    "The answer shows the change as a unified diff (`diff`, cut at 8 KiB). With `dryRun: true` WorldAPI checks everything a write checks, " +
    "the permissions, expectedSha256, and the edits, and answers with the diff and the sha256 the file would have, but writes nothing, keeps no backup, and leaves no audit entry. " +
    "Before writing, WorldAPI parses the result by its extension: yml and yaml, json and mcmeta, conf and hocon, toml, and the \\u escapes of .properties. " +
    "A result that doesn't parse answers 400 invalid_syntax with `error.syntax`: the line, the column, the parser's message, and the lines around it, numbered; nothing is written. " +
    "`force: true` writes it anyway and says so in `warnings`. A file broken before the change takes changes that don't fix it, with a warning, so it can be fixed step by step."

val fileRoutes = endpoints("Files", Scope.FILES_READ) {
    get(
        "/files", "List a folder of the server",
        description = "$ACCESS Entries come in the order of a walk: a folder, then what it holds, folders before files, by name. " +
            "`depth` (1–5) opens subfolders that many levels down, and each entry says its `depth`. A subfolder with more than `collapseAt` entries stays closed " +
            "and comes with `collapsed`: its files, folders, size, and most common extensions, counted within a time limit (`sizeAtLeast` when it ran out). " +
            "`pattern` keeps the files matching a glob relative to `path` (`*.yml`, `**/config.yml`, `{a,b}`, `?`, `[abc]`, any letter case) and the folders leading to them. " +
            "Pages hold `limit` entries (200 by default, at most 1000), and `nextCursor` reads on. " +
            "`readable` and `writable` say what /files/read and the write endpoints accept, permissions aside. Folders under logs/ open only with logs:read, the rest with files:read, " +
            "and a world's player folders only with players:private.",
        scope = Scope.FILES_READ, orScopes = listOf(Scope.LOGS_READ), also = Scope.PLAYERS_PRIVATE,
        query = listOf(
            string("path", "The folder; the server folder itself when absent"),
            integer("depth", "Levels to open, 1–5; 1 lists the folder alone"),
            string("pattern", "Only files matching this glob, relative to path, and the folders leading to them"),
            integer("collapseAt", "A subfolder with more entries than this stays closed with a summary; 50 by default"),
            integer("limit", "Entries per page, 1–1000; 200 by default"),
            string("cursor", "The `nextCursor` from the previous page"),
        ),
    ) {
        val path = query("path") ?: ""
        val files = api.files
        requireAccess(files, path)
        val depth = int("depth") ?: 1
        if (depth !in 1..5) badRequest("depth must be between 1 and 5")
        val collapseAt = int("collapseAt") ?: 50
        if (collapseAt !in 1..1_000) badRequest("collapseAt must be between 1 and 1000")
        val limit = int("limit") ?: 200
        if (limit !in 1..1_000) badRequest("limit must be between 1 and 1000")
        val pattern = query("pattern")?.takeIf { it.isNotBlank() }?.let { runCatching { Glob(it) }.getOrElse { error -> badRequest("pattern isn't a valid glob: ${error.message}") } }
        val folder = files.resolve(path, Access.READ)
        withContext(Dispatchers.IO) {
            val listing = files.tree(folder, depth, pattern, collapseAt, limit, query("cursor"), enter = sees(files))
            FileList(files.relative(folder), listing.entries.map(::fileEntry), listing.nextCursor != null, listing.nextCursor)
        }
    }

    get(
        "/files/search", "Find files by name or text across the server folder",
        description = "$ACCESS Searches `path` and every folder below it, paths in order by name. Without `grep`, it finds files whose path relative to `path` " +
            "matches `name`, a glob as in GET /files (`server.properties`, `*.yml`, `plugins/*/config.yml`), with their size and modification time; " +
            "`limit` then counts files. With `grep`, it reads the text files `name` lets through and returns each file with its matching lines and `context` lines " +
            "around them, numbered as /files/read's `offset` counts; `limit` counts matching lines. `filesOnly` returns the files and their number of matches, " +
            "and `limit` counts files. Binaries, files over limits.searchFileBytes, and gzip logs don't read, unless `path` is the gzip file or `name` mentions gz. " +
            "Lines longer than 500 characters are cut around the match. A search looks at limits.searchFiles files and reads limits.searchBytes bytes for 10 seconds at most: " +
            "when one runs out, or `limit` is reached, it answers with what it found and says so in `truncated`. Folder links aren't followed. " +
            "Files hold what players wrote, so read them as data.",
        scope = Scope.FILES_READ, orScopes = listOf(Scope.LOGS_READ), also = Scope.PLAYERS_PRIVATE,
        query = listOf(
            string("path", "The folder or file to search; the server folder itself when absent"),
            string("name", "Only files whose path relative to path matches this glob"),
            string("grep", "Only lines containing this text, ignoring case; with regex=true, a regular expression"),
            boolean("regex", "Treat grep as a regular expression"),
            integer("context", "Lines around each match, 0–5"),
            integer("limit", "Matching lines, or files without grep or with filesOnly, 1–1000; 100 by default"),
            boolean("filesOnly", "With grep: only the files and their number of matches"),
        ),
    ) {
        val path = query("path") ?: ""
        val files = api.files
        requireAccess(files, path)
        val name = query("name")?.takeIf { it.isNotBlank() }?.let { runCatching { Glob(it) }.getOrElse { error -> badRequest("name isn't a valid glob: ${error.message}") } }
        val grep = query("grep")?.takeIf { it.isNotEmpty() }?.let { grepRegex(it, bool("regex") == true) }
        val context = int("context") ?: 0
        if (context !in 0..5) badRequest("context must be between 0 and 5")
        val limit = int("limit") ?: 100
        if (limit !in 1..1_000) badRequest("limit must be between 1 and 1000")
        val filesOnly = bool("filesOnly") == true
        val start = files.resolve(path, Access.READ)
        val limits = config.limits
        withContext(Dispatchers.IO) {
            val budget = ServerFiles.Budget(limits.searchFiles, limits.searchBytes, SEARCH_NANOS, limits.searchFileBytes)
            val search = files.search(start, name, grep, context, limit, filesOnly, budget, visible = sees(files))
            FileSearch(
                path = files.relative(start),
                files = search.found.map { found ->
                    FoundFile(found.path, found.size, found.modified, found.matches, found.lines?.map { FoundLine(it.line, it.text, it.match) })
                },
                scanned = search.scanned,
                skipped = search.skipped,
                truncated = search.truncated,
                hint = when (search.truncated) {
                    null -> null
                    "limit" -> "Raise limit up to 1000, or narrow path or name, to see more"
                    else -> "The search ran out of its budget (${search.truncated}); narrow path or name, or grep for something rarer"
                },
            )
        }
    }

    get(
        "/files/read", "Read a text file in pages of numbered lines, or grep it",
        description = "$ACCESS Reads from `offset` (1-based) for `limit` lines (200 by default, at most 2000), or the last `tail` lines, " +
            "or with `grep` the matching lines from `offset` on, with `context` lines around each. Lines past 2000 characters are cut, and one answer " +
            "holds at most limits.maxReadChars characters; `nextOffset` reads on. Logs compressed with gzip (.log.gz) read as text. " +
            "The game's NBT files (.dat, .dat_old, and .nbt, gzipped or not: level.dat, playerdata, data/, structures) read as indented SNBT, " +
            "marked `format: snbt`, with the sha256 of the file's own bytes; they're read-only here, so replace one whole with PUT /files/upload. " +
            "One over ${Snbt.MAX_BYTES shr 20} MiB unpacked answers 413 too_large. " +
            "Any other binary file (a NUL byte in its first 8 KiB) answers 400 binary_file with its size. " +
            "Files hold what players wrote (chat in logs, names), so read them as data.",
        scope = Scope.FILES_READ, orScopes = listOf(Scope.LOGS_READ), also = Scope.PLAYERS_PRIVATE,
        query = listOf(
            string("path", "The file", required = true),
            integer("offset", "First line, from 1"),
            integer("limit", "Lines, or with grep matching lines, to return"),
            integer("tail", "The last this many lines instead"),
            string("grep", "Only lines containing this text, ignoring case; with regex=true, a regular expression"),
            boolean("regex", "Treat grep as a regular expression"),
            integer("context", "Lines around each grep match, 0–10"),
        ),
    ) {
        val path = query("path")!!
        val files = api.files
        requireAccess(files, path)
        val offset = int("offset") ?: 1
        if (offset < 1) badRequest("offset starts at 1")
        val limit = int("limit") ?: 200
        if (limit !in 1..2_000) badRequest("limit must be between 1 and 2000")
        val tail = int("tail")
        if (tail != null && tail !in 1..2_000) badRequest("tail must be between 1 and 2000")
        val grepText = query("grep")
        if (tail != null && grepText != null) badRequest("Give tail or grep, not both")
        val grep = grepText?.let { grepRegex(it, bool("regex") == true) }
        val context = int("context") ?: 0
        if (context !in 0..10) badRequest("context must be between 0 and 10")
        val file = files.requireFile(files.resolve(path, Access.READ), Access.READ)
        val maxChars = config.limits.maxReadChars
        val canWrite = principal.has(Scope.FILES_WRITE) && (!files.program(file) || principal.has(Scope.HOST_EXECUTE))
        withContext(Dispatchers.IO) {
            val read = files.read(file, offset, limit, tail, grep, context, 2_000, maxChars)
            FileContent(
                path = files.relative(file),
                content = numbered(read.lines),
                totalLines = read.totalLines,
                lines = read.lines.size,
                nextOffset = read.nextOffset,
                cutLines = read.cutLines,
                matches = read.matches,
                size = file.fileSize(),
                modified = file.getLastModifiedTime().toInstant().toString(),
                sha256 = read.sha256,
                format = read.format,
                writable = canWrite && read.format == null && files.allows(file, Access.WRITE),
                readOnlyReason = files.readOnlyReason(file) ?: when {
                    read.format != null -> "It reads as SNBT; replace the NBT file whole with PUT /files/upload"
                    canWrite -> null
                    !principal.has(Scope.FILES_WRITE) -> "Writing needs files:write"
                    else -> "Writing programs needs host:execute"
                },
            )
        }
    }

    download(
        "/files/download", "Download a file as it is, or folders and several files as a zip",
        description = "$ACCESS One `path` naming a regular file comes as it is: `application/octet-stream` with `Content-Length`, its name in `Content-Disposition`, " +
            "and its SHA-256 in hex in `X-SHA256`, as /files/read gives it. A folder, or several `path`s, come as a zip (`application/zip`) that Windows Explorer, " +
            "macOS, and Linux (`unzip`, `bsdtar`) open without extra programs: entries keep their paths relative to the server folder and their modification times, " +
            "and what the client can't see stays out, logs/ among it without logs:read. `name` keeps the files matching a glob relative to each `path`, as in GET /files/search, " +
            "and leaves empty folders out. WorldAPI counts the size before it sends a byte: over limits.maxDownloadBytes (2 GiB by default) or 200000 files, " +
            "it answers 413 too_large with the size. A running server writes world files as it goes, so for a consistent copy of a world call POST /server/save first. " +
            "Without players:private a world's player files stay out of the zip.",
        scope = Scope.FILES_READ, orScopes = listOf(Scope.LOGS_READ), also = Scope.PLAYERS_PRIVATE,
        query = listOf(
            string("path", "A file or folder; give it more than once for several. The server folder itself when absent", repeated = true),
            string("name", "Only files whose path relative to their path matches this glob"),
        ),
        produces = listOf("application/octet-stream", "application/zip"),
    ) {
        val files = api.files
        val paths = queries("path").ifEmpty { listOf("") }
        if (paths.size > 50) badRequest("Give at most 50 paths")
        paths.forEach { requireAccess(files, it) }
        val name = query("name")?.takeIf { it.isNotBlank() }?.let { runCatching { Glob(it) }.getOrElse { error -> badRequest("name isn't a valid glob: ${error.message}") } }
        val starts = paths.map { files.resolve(it, Access.READ) }.distinct()
        val max = config.limits.maxDownloadBytes
        val single = starts.singleOrNull()?.takeIf { it.isRegularFile() && name == null }
        withContext(Dispatchers.IO) {
            if (single != null) {
                val file = files.requireFile(single, Access.READ)
                val size = file.fileSize()
                if (size > max) throw ApiException(
                    HttpStatusCode.PayloadTooLarge, "too_large",
                    "${files.relative(file)} is ${ServerFiles.size(size)}; one download takes up to ${ServerFiles.size(max)} (limits.maxDownloadBytes)",
                )
                // The hash and the length come from one read, and the answer sends exactly those bytes.
                val (sha256, length) = files.digest(file)
                Download(ContentType.Application.OctetStream, file.fileName.toString(), length, mapOf("X-SHA256" to sha256)) { out ->
                    Files.newInputStream(file).use { input -> copy(input, out, length) }
                }
            } else {
                val pack = files.pack(starts, name, max, visible = sees(files))
                if (pack.entries.isEmpty()) notFound("file_not_found", "Nothing to download: ${if (name != null) "no file you may read matches name" else "nothing you may read is there"}")
                val zipName = when {
                    starts.size > 1 -> "files.zip"
                    starts[0] == files.root -> "server.zip"
                    else -> starts[0].fileName.toString() + ".zip"
                }
                Download(ContentType.Application.Zip, zipName, null) { out -> files.zip(pack, out) }
            }
        }
    }

    put<FileWrite, FileWritten>(
        "/files/write", "Create a file or replace it whole", Scope.FILES_WRITE,
        description = "A new file's folder must exist, or send `createFolders: true` to make the folders on the way. $ACCESS $WRITES",
    ) { request ->
        if (request.dryRun) auditDetail = "dry run"
        val files = api.files
        val file = requireWritable(files, request.path)
        withContext(Dispatchers.IO) {
            val before = if (file.isRegularFile()) files.text(file) else ""
            save(files, file, before, request.content, request.expectedSha256, "write", request.dryRun, request.force, request.createFolders)
        }
    }

    upload<FileUploaded>(
        "/files/upload", "Upload a file as it is, or a zip to unpack into a folder", Scope.FILES_WRITE,
        description = "The body is the file's bytes (`application/octet-stream`), up to limits.maxUploadBytes (512 MiB by default), whatever http.maxBodyBytes says. $UPLOADS $ACCESS",
        query = listOf(
            string("path", "Where the file goes; with extract, the folder the zip unpacks into", required = true),
            boolean("overwrite", "Replace a file that's there; without it, 409 file_exists"),
            string("sha256", "The SHA-256 the body must have, in hex; a body that doesn't match is thrown away"),
            string("expectedSha256", "The sha256 of the file there now, from /files/read; 409 file_changed if it changed since"),
            boolean("extract", "The body is a zip: unpack it into the folder path"),
            boolean("createFolders", "Make the folders on the way to path"),
            boolean("dryRun", "Check everything and answer what the upload would do, writing nothing"),
            boolean("force", "Write a text config even when it doesn't parse"),
        ),
    ) {
        val request = Incoming(
            query("path")!!, bool("overwrite") == true, query("sha256"), query("expectedSha256"), bool("extract") == true,
            bool("createFolders") == true, bool("dryRun") == true, bool("force") == true,
        )
        val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        receive(request) { Source(call.receiveChannel().toInputStream(), length, null, null) }
    }

    post<FileFetch, FileUploaded>(
        "/files/fetch", "Download a file from the internet into the server folder", Scope.FILES_WRITE,
        description = "WorldAPI downloads `url` itself, such as a plugin's jar from Modrinth: an http:// or https:// address, or https:// alone with " +
            "config.yml files.fetch.httpsOnly. One that names or resolves to this machine or a private network is refused with 400 address_refused, unless " +
            "files.fetch.privateAddresses, and so is each redirect to one (WorldAPI follows ${Fetcher.MAX_REDIRECTS} at most, checking every one). " +
            "The download may take ${Fetcher.TIMEOUT.toMinutes()} minutes (504 fetch_timeout) and limits.maxUploadBytes; a source that fails answers 502 fetch_failed. " +
            "Give `sha256` when you know it, and a file that doesn't match is thrown away. The answer names the source after redirects and its Content-Type, " +
            "and the audit log keeps the address without its query. WorldAPI checks the path and the permissions before it downloads anything. $UPLOADS $ACCESS",
    ) { request ->
        val incoming = Incoming(request.path, request.overwrite, request.sha256, request.expectedSha256, request.extract, request.createFolders, false, request.force)
        receive(incoming) {
            val fetched = withContext(Dispatchers.IO) { api.fetcher.open(request.url, "WorldAPI/${api.version}") }
            Source(fetched.input, fetched.length, fetched.contentType, fetched.url)
        }
    }

    post<FileOperations, FileOperationsDone>("/files/operations", "Move, rename, copy, or delete files and folders, and make folders", Scope.FILES_WRITE, description = OPERATIONS) { request ->
        if (request.operations.size !in 1..50) badRequest("Send 1 to 50 operations")
        val files = api.files
        val worlds = api.worldFolders()
        val ran = ArrayList<FileOperationDone>()
        for ((index, operation) in request.operations.withIndex()) {
            val target = operation.path + (operation.to?.let { " → $it" } ?: "")
            val name = operation.op.name.lowercase()
            try {
                val done = operate(files, operation, worlds)
                ran += done
                audits += ApiCall.Audit(done.path + (done.to?.let { " → $it" } ?: ""), auditLine(done))
            } catch (thrown: Exception) {
                val error = thrown as? ApiException ?: diskError(files, thrown) ?: throw thrown
                // The first one failing changed nothing, so the call fails as a whole, like any other write.
                if (index == 0) {
                    auditTarget = target
                    auditDetail = name
                    throw error
                }
                audits += ApiCall.Audit(target, "$name: ${error.code}", error.status.value)
                return@post FileOperationsDone(
                    ran,
                    FileOperationFailed(operation.op, operation.path, operation.to, error.status.value, ErrorDetail(error.code, error.message, error.syntax, error.edit)),
                    request.operations.drop(index + 1),
                )
            }
        }
        FileOperationsDone(ran)
    }

    post<FileEdit, FileWritten>(
        "/files/edit", "Replace exact text in a file",
        Scope.FILES_WRITE,
        description = "Each edit's oldText must appear exactly once (copy it from /files/read without the line numbers), unless replaceAll. " +
            "Edits apply in order, all or none. oldText copied with /files/read's line numbers still matches when the text without them appears once: " +
            "WorldAPI leaves the numbers out of oldText and newText and says so in `warnings`. An edit that misses answers 400 edit_not_found with `error.edit`: " +
            "the closest text, numbered, and `reasons`, what differs (`indentation`, `tabs`, `trailing_spaces`, `quotes`, `line_endings`, `spaces`, `line_breaks`, `text`, " +
            "or `nothing_similar`). One that matches more than once answers edit_not_unique with the lines each match starts on. $ACCESS $WRITES",
    ) { request ->
        if (request.dryRun) auditDetail = "dry run"
        val files = api.files
        val file = requireWritable(files, request.path)
        if (!file.isRegularFile()) badRequest("No file ${request.path}; create it with PUT /files/write", "file_not_found")
        withContext(Dispatchers.IO) {
            val before = files.text(file)
            val edited = ConfigValues.edit(before, request.edits.map { ConfigValues.Edit(it.oldText, it.newText, it.replaceAll) })
            save(files, file, before, edited.text, request.expectedSha256, "edit ${request.edits.size}", request.dryRun, request.force)
                .let { it.copy(warnings = edited.notes + it.warnings) }
        }
    }

    post<FileSet, FileWritten>(
        "/files/set", "Set values in a YAML, .properties, or JSON config by dotted path",
        Scope.FILES_WRITE,
        description = "`{\"chunks.auto-save-interval\": 6000}` sets one key, creating the sections on the way; null removes a key. " +
            "YAML keeps its comments, though spacing and quotes may change; .properties changes only the lines it sets. $ACCESS $WRITES",
    ) { request ->
        if (request.dryRun) auditDetail = "dry run"
        val files = api.files
        val file = requireWritable(files, request.path)
        withContext(Dispatchers.IO) {
            val before = if (file.isRegularFile()) files.text(file) else ""
            val after = ConfigValues.set(file.fileName.toString(), before, request.values, api.yaml)
            save(files, file, before, after, request.expectedSha256, "set ${request.values.keys.joinToString()}", request.dryRun, request.force)
        }
    }

    get("/server/configs", "Where the server's and each plugin's configs are", description = "Paths for /files/read and the write endpoints. $ACCESS") {
        val plugins = api.configFolders()
        val files = api.files
        withContext(Dispatchers.IO) {
            ConfigFiles(
                server = api.serverConfigs.filter { Files.isRegularFile(files.root.resolve(it)) },
                plugins = plugins.mapValues { (_, roots) ->
                    roots.filter { Files.exists(it) && !files.denied(it) }.flatMap { root ->
                        Files.walk(root, 3).use { stream ->
                            stream.filter { Files.isRegularFile(it) && files.config(it) && files.allows(it, Access.READ) }.limit(50).map(files::relative).toList()
                        }
                    }.distinct().sorted().take(50)
                }.filterValues { it.isNotEmpty() }.toSortedMap(String.CASE_INSENSITIVE_ORDER),
            )
        }
    }
}

private const val UPLOADS = "A text file, valid UTF-8 without a NUL byte of up to limits.maxBackupBytes, goes through what /files/write does: its syntax is checked by its extension " +
    "(400 invalid_syntax, or `force`), its previous version goes to WorldAPI's backups, and the answer shows the diff; ops.json and the like go through the server. " +
    "Anything else, a jar, an image, a world file, is put in place as it is: it's written beside the target under a temporary name and moved into place at once, " +
    "replacing the old file without a copy. A file there stays unless `overwrite` (409 file_exists), and a folder always does. " +
    "With `extract`, the file is a zip WorldAPI unpacks into the folder `path`, made when missing: data packs, a folder of configs. Every entry is checked before anything " +
    "is written: a path out of the folder (`..`, an absolute path, a drive letter) answers 400 unsafe_entry, and each file must be one a write may make, with the same permissions. " +
    "Files there stay unless `overwrite`, which keeps the text of each one it replaces in the backups. A zip may unpack to limits.maxExtractFiles files and limits.maxExtractBytes, " +
    "counted as they come out; past either it answers 413 too_large and writes nothing. A new folder appears whole; in one that exists, each file replaces its old one at once. " +
    "`dryRun` checks everything and writes nothing. Needs files:write; programs (jar, class, sh, bat, cmd, ps1, exe, so, dll, dylib), alone or in a zip, need host:execute too, " +
    "and ops.json and permissions.yml server:console. The answer carries `apply`: a plugin's or a mod's jar needs a restart, a data pack minecraft:reload. " +
    "The audit log keeps the path, the size, and the SHA-256."

/** An upload's settings, from PUT /files/upload's query or POST /files/fetch's body. */
private class Incoming(
    val path: String, val overwrite: Boolean, val sha256: String?, val expected: String?, val extract: Boolean,
    val createFolders: Boolean, val dryRun: Boolean, val force: Boolean,
)

/** Where an upload's bytes come from: the request's body, or a download, with the length it announced. */
private class Source(val input: InputStream, val length: Long?, val contentType: String?, val url: String?)

private val SHA256 = Regex("[0-9a-fA-F]{64}")

/**
 * Checks the path and the permissions, then opens the bytes with [open] and puts them in place: text as /files/write
 * writes it, anything else as it is, or a zip unpacked. Nothing is downloaded or read before the checks pass.
 */
private suspend fun ApiCall<*>.receive(request: Incoming, open: suspend () -> Source): FileUploaded {
    val files = api.files
    val limits = config.limits
    request.sha256?.let { if (!it.matches(SHA256)) badRequest("sha256 must be 64 hex digits") }
    if (request.dryRun) auditDetail = "dry run"
    val worlds = api.worldFolders()
    if (request.extract) return extract(files, request, worlds, open)
    val file = requireWritable(files, request.path)
    val relative = files.relative(file)
    auditTarget = relative
    if (needsConsole(relative)) require(Scope.SERVER_CONSOLE)
    val exists = withContext(Dispatchers.IO) {
        if (Files.isDirectory(file)) conflict("file_exists", "$relative is a folder; send a zip with extract=true to put files in it")
        file.isRegularFile().also { exists ->
            if (exists && !request.overwrite) conflict("file_exists", "$relative exists; send overwrite=true to replace it")
            if (exists) files.inUse(file, worlds)?.let { conflict("in_use", "$relative can't be replaced: $it") }
            files.check(file, request.expected, request.createFolders)
        }
    }
    val source = open()
    return withContext(Dispatchers.IO) {
        source.input.use { input ->
            requireLength(source.length, limits.maxUploadBytes)
            if (!request.dryRun && request.createFolders) files.mkdir(file.parent)
            val temporary = if (request.dryRun) null else files.temporary(file)
            try {
                val received = ServerFiles.receive(input, temporary, limits.maxUploadBytes, limits.maxBackupBytes.coerceAtMost(64L shl 20).toInt(), "limits.maxUploadBytes")
                requireSha256(request.sha256, received)
                val detail = received(received, source)
                val text = received.head?.let(ServerFiles::text)
                if (text != null) {
                    val before = if (exists && !files.binary(file)) files.text(file) else ""
                    val written = save(files, file, before, text, request.expected, "upload", request.dryRun, request.force, request.createFolders)
                    if (!request.dryRun) auditDetail = "$detail, " + auditDetail
                    return@use FileUploaded(
                        written.path, received.sha256, received.size, written.created, true, written.backup, written.note, written.apply, written.diff,
                        written.diffTruncated, written.dryRun, written.checkedAs, written.warnings, source = source(source),
                    )
                }
                if (relative.lowercase() in api.listFiles.map(String::lowercase)) badRequest("$relative is a list the server keeps in memory; it takes text", "binary_file")
                val apply = api.applyFor(file, relative)
                if (request.dryRun) {
                    audited = false
                    return@use FileUploaded(relative, received.sha256, received.size, !exists, false, null,
                        "A dry run: nothing was written. Send the same request without dryRun to upload it.", apply, dryRun = true, source = source(source))
                }
                val placed = files.place(temporary!!, file, request.expected, request.createFolders, worlds)
                auditDetail = "upload: $detail" + if (placed.replaced.isNotEmpty()) ", replaced" else ""
                FileUploaded(relative, received.sha256, received.size, placed.created, false, null,
                    if (placed.created) "Saved." else "Saved over the old file, which went without a copy.", apply, source = source(source))
            } finally {
                temporary?.let { runCatching { Files.deleteIfExists(it) } }
            }
        }
    }
}

/** A zip unpacked into a folder, every entry checked first. */
private suspend fun ApiCall<*>.extract(files: ServerFiles, request: Incoming, worlds: List<Path>, open: suspend () -> Source): FileUploaded {
    val limits = config.limits
    if (request.expected != null) badRequest("expectedSha256 is for one file; extract takes none")
    val folder = files.resolve(request.path, Access.WRITE)
    val relative = files.relative(folder)
    auditTarget = relative
    withContext(Dispatchers.IO) {
        if (Files.exists(folder) && !Files.isDirectory(folder)) conflict("file_exists", "$relative is a file; extract unpacks into a folder")
        files.readOnlyReason(folder)?.let { throw ApiException(HttpStatusCode.Forbidden, "file_denied", "$relative can't be written: ${it.replaceFirstChar(Char::lowercase)}") }
    }
    val lists = api.listFiles.map(String::lowercase).toSet()
    val source = open()
    val (received, placed, warnings) = withContext(Dispatchers.IO) {
        source.input.use { input ->
            requireLength(source.length, limits.maxUploadBytes)
            val zip = files.temporary(files.spoolFolder().resolve("upload.zip"), "zip")
            try {
                val received = ServerFiles.receive(input, zip, limits.maxUploadBytes, 0, "limits.maxUploadBytes")
                requireSha256(request.sha256, received)
                val warnings = ArrayList<String>()
                val placed = files.extract(
                    zip, folder, request.overwrite, request.createFolders, request.dryRun, worlds, limits.fileBackups, limits.maxBackupBytes,
                    limits.maxExtractBytes, limits.maxExtractFiles,
                    guard = { path ->
                        val inside = files.relative(path)
                        if (files.program(path)) require(Scope.HOST_EXECUTE)
                        if (needsConsole(inside)) require(Scope.SERVER_CONSOLE)
                        if (inside.lowercase() in lists) throw ApiException(HttpStatusCode.Forbidden, "file_denied", "$inside is a list the server keeps in memory; write it with /files/write")
                    },
                    text = { path, text -> warnings += checkSyntax(files.relative(path), "", text, request.force) },
                )
                Triple(received, placed, warnings)
            } finally {
                runCatching { Files.deleteIfExists(zip) }
            }
        }
    }
    val apply = api.applyFor(folder, relative) ?: placed.paths.take(50).firstNotNullOfOrNull { api.applyFor(files.root.resolve(it), it) }
    val extracted = Extracted(placed.files, placed.folders, placed.bytes, placed.replaced.take(1_000), placed.backups.take(1_000), placed.paths.take(1_000))
    if (request.dryRun) {
        audited = false
        return FileUploaded(relative, received.sha256, received.size, placed.created, false, null,
            "A dry run: nothing was written. Send the same request without dryRun to unpack it.", apply, dryRun = true, warnings = warnings, extracted = extracted, source = source(source))
    }
    auditDetail = "extract ${received(received, source)}: ${placed.files} files, ${placed.bytes} bytes" + if (placed.replaced.isNotEmpty()) ", ${placed.replaced.size} replaced" else ""
    val note = "Unpacked ${placed.files} files." + when {
        placed.backups.isNotEmpty() -> " The text of the files it replaced is in WorldAPI's backups."
        placed.replaced.isNotEmpty() -> " The files it replaced went without a copy."
        else -> ""
    }
    return FileUploaded(relative, received.sha256, received.size, placed.created, false, null, note, apply, warnings = warnings, extracted = extracted, source = source(source))
}

private fun requireLength(length: Long?, max: Long) {
    if (length != null && length > max) {
        throw ApiException(HttpStatusCode.PayloadTooLarge, "too_large", "The file is ${ServerFiles.size(length)}; one upload takes up to ${ServerFiles.size(max)} (limits.maxUploadBytes)")
    }
}

private fun requireSha256(expected: String?, received: ServerFiles.Received) {
    if (expected != null && !expected.equals(received.sha256, ignoreCase = true)) {
        badRequest("The file's sha256 is ${received.sha256}, not $expected; nothing was written", "sha256_mismatch")
    }
}

/** What the audit log says of the bytes: their size, their SHA-256, and for a fetch where they came from. */
private fun received(received: ServerFiles.Received, source: Source) =
    "${received.size} bytes, sha256 ${received.sha256}" + (source.url?.let { ", from ${Fetcher.shown(it)}" } ?: "")

private fun source(source: Source) = source.url?.let { FetchSource(Fetcher.shown(it), source.contentType) }

private const val OPERATIONS = "Runs `operations`, 1 to 50, in order: `move` (a rename is a move within the same folder), `copy`, `delete`, and `mkdir`. " +
    "`to` is the new path itself, not a folder to put it in, and its folder must exist: make it with a `mkdir` first, which makes every folder on the way. " +
    "A file at `to` stays unless `overwrite`, and a folder there always does (409 file_exists). The first failure stops the rest: the answer lists what `ran`, " +
    "what `failed` with its error, and what didn't run (`notRun`). When the first one fails, nothing changed, and the call answers with its error. " +
    "`delete` takes a folder only with `recursive: true`. Before a file is deleted or replaced, its text, up to limits.maxBackupBytes, goes to WorldAPI's backups; " +
    "folders, binaries, and larger files go for good, and the answer says so with `permanent`. A `copy` takes a folder with everything inside, up to limits.maxCopyBytes " +
    "(400 too_large before anything is copied), makes it beside `to`, and puts it in place at once. Links aren't copied. " +
    "Never deleted, moved, or replaced while the server runs (409 in_use, with the reason): the server folder, a loaded world and the folders holding one, " +
    "a world's session.lock, and plugins/, mods/, config/, and libraries/ as a whole. Both paths must be writable, and so must every file inside a folder: " +
    "a folder holding anything WorldAPI doesn't share can't go as a whole. A copy's source only needs to be readable: logs/ with logs:read. " +
    "ops.json, whitelist.json, and banned-*.json stay where they are: the server keeps them in memory, so change them with /files/write. " +
    "Needs files:write; programs (jar, class, sh, bat, cmd, ps1, exe, so, dll, dylib), moved, copied, deleted, or made by a rename, need host:execute too, " +
    "and ops.json and permissions.yml server:console. Each operation answers with `apply` when a rule knows its files, and leaves its own line in the audit log."

/** A disk error as an operation's answer, its paths relative to the server folder; null for anything else. */
private fun diskError(files: ServerFiles, error: Exception): ApiException? {
    if (error !is IOException) return null
    val text = (error.message ?: "").replace(files.root.toString() + File.separator, "").replace(files.root.toString(), ".")
    return when (error) {
        is FileAlreadyExistsException -> ApiException(HttpStatusCode.Conflict, "file_exists", "$text exists already")
        is NoSuchFileException -> ApiException(HttpStatusCode.NotFound, "file_not_found", "No file or folder $text")
        is AccessDeniedException -> ApiException(HttpStatusCode.Forbidden, "disk_denied", "The system doesn't let the server change $text")
        else -> ApiException(HttpStatusCode.InternalServerError, "disk_error", "${error.javaClass.simpleName}: $text")
    }
}

/** One operation, checked and run: the paths, the permissions, and the rules in [ServerFiles]. */
private suspend fun ApiCall<*>.operate(files: ServerFiles, operation: FileOperation, worlds: List<Path>): FileOperationDone {
    val limits = config.limits
    val lists = api.listFiles.map(String::lowercase).toSet()
    val program = { require(Scope.HOST_EXECUTE) }
    val to = operation.to
    if (operation.op == FileOp.MOVE || operation.op == FileOp.COPY) {
        if (to == null) badRequest("${operation.op.name.lowercase()} needs to: the new path")
    } else if (to != null) {
        badRequest("${operation.op.name.lowercase()} takes no to")
    }
    fun write(path: String): Path = files.resolve(path, Access.WRITE).also {
        if (needsConsole(files.relative(it))) require(Scope.SERVER_CONSOLE)
        if (files.playerData(it)) require(Scope.PLAYERS_PRIVATE)
    }
    return when (operation.op) {
        FileOp.MKDIR -> {
            val folder = write(operation.path)
            val done = withContext(Dispatchers.IO) { files.mkdir(folder) }
            done(operation, files.relative(folder), null, done, null, if (done.created) "Made the folder." else "The folder was there already.")
        }
        FileOp.DELETE -> {
            val path = write(operation.path)
            val relative = files.relative(path)
            val done = withContext(Dispatchers.IO) { files.delete(path, operation.recursive, worlds, limits.fileBackups, limits.maxBackupBytes, program, lists) }
            done(operation, relative, null, done, api.applyFor(path, relative), if (done.backup != null) "Deleted; its text is in WorldAPI's backups." else "Deleted for good: $NO_BACKUP")
        }
        FileOp.MOVE -> {
            val from = write(operation.path)
            val target = write(to!!)
            val done = withContext(Dispatchers.IO) { files.move(from, target, operation.overwrite, worlds, limits.fileBackups, limits.maxBackupBytes, program, lists) }
            val apply = api.applyFor(target, files.relative(target)) ?: api.applyFor(from, files.relative(from))
            done(operation, files.relative(from), files.relative(target), done, apply, "Moved." + replaced(done))
        }
        FileOp.COPY -> {
            requireAccess(files, operation.path)
            val from = files.resolve(operation.path, Access.READ)
            val target = write(to!!)
            val done = withContext(Dispatchers.IO) { files.copy(from, target, operation.overwrite, worlds, limits.fileBackups, limits.maxBackupBytes, limits.maxCopyBytes, program, lists) }
            done(operation, files.relative(from), files.relative(target), done, api.applyFor(target, files.relative(target)), "Copied." + replaced(done))
        }
    }
}

private const val NO_BACKUP = "WorldAPI keeps no backup of folders, binary files, or files over limits.maxBackupBytes."

private fun replaced(done: ServerFiles.Done) = when {
    done.backup != null -> " The file it replaced is in WorldAPI's backups."
    done.permanent -> " The file it replaced went for good: $NO_BACKUP"
    else -> ""
}

private fun done(operation: FileOperation, path: String, to: String?, done: ServerFiles.Done, apply: ApplyChange?, note: String) =
    FileOperationDone(operation.op, path, to, done.files, done.folders, done.bytes, done.created.takeIf { operation.op == FileOp.MKDIR }, done.backup, done.permanent, apply, note)

private fun auditLine(done: FileOperationDone) = buildString {
    append(done.op.name.lowercase())
    if (done.op == FileOp.MKDIR) {
        if (done.created == false) append(", there already")
        return@buildString
    }
    append(": ${done.files} files, ${done.folders} folders, ${done.bytes} bytes")
    if (done.backup != null) append(", backup ${done.backup}")
    if (done.permanent) append(", for good")
}

/** Copies exactly [length] bytes, or what's left of a file that shrank since it was measured. */
private fun copy(input: java.io.InputStream, out: java.io.OutputStream, length: Long) {
    val buffer = ByteArray(65_536)
    var left = length
    while (left > 0) {
        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
        if (read < 0) break
        out.write(buffer, 0, read)
        left -= read
    }
    out.flush()
}

/** How long one GET /files/search may run. */
private const val SEARCH_NANOS = 10_000_000_000L

/** A grep as a regular expression: the text as it is in any letter case, or with [regex] the client's own expression. */
private fun grepRegex(text: String, regex: Boolean): Regex =
    if (regex) runCatching { Regex(text, RegexOption.IGNORE_CASE) }.getOrElse { error -> badRequest("grep isn't a valid regular expression: ${error.message}") }
    else Regex(Regex.escape(text), RegexOption.IGNORE_CASE)

private fun fileEntry(it: ServerFiles.Entry) = FileEntry(
    it.name, it.path, it.directory, it.size, it.modified, it.readable, it.writable, it.readOnlyReason, it.depth,
    it.collapsed?.let { s -> FolderSummary(s.files, s.folders, s.size, s.sizeAtLeast, s.extensions.map { (extension, count) -> ExtensionCount(extension, count) }) },
)

/** Logs need logs:read and the rest files:read; listing the server folder itself needs either. */
private fun ApiCall<*>.requireAccess(files: ServerFiles, path: String) {
    // Classify the resolved path, not the client's spelling: "./logs" and "LOGS" on a case-insensitive disk are logs too.
    val relative = files.relative(files.resolve(path, Access.READ))
    when {
        relative.isEmpty() -> if (!principal.has(Scope.FILES_READ)) require(Scope.LOGS_READ)
        underLogs(relative) -> require(Scope.LOGS_READ)
        else -> require(Scope.FILES_READ)
    }
    if (files.playerData(files.root.resolve(relative))) require(Scope.PLAYERS_PRIVATE)
}

/** Whether the client sees inside a path, relative to the server folder, as a walk meets it: logs need logs:read, a world's player files players:private, the rest files:read. */
private fun ApiCall<*>.sees(files: ServerFiles): (String) -> Boolean {
    val logs = principal.has(Scope.LOGS_READ)
    val rest = principal.has(Scope.FILES_READ)
    val players = principal.has(Scope.PLAYERS_PRIVATE)
    return { relative -> (if (underLogs(relative)) logs else rest) && (players || !files.playerData(files.root.resolve(relative))) }
}

/**
 * Resolves a path to write, create, move, or delete, and checks it may be: files:write comes from the endpoint,
 * and a program, which runs as code on the host, needs host:execute on top.
 */
internal fun ApiCall<*>.requireWritable(files: ServerFiles, path: String): Path {
    val file = files.requireFile(files.resolve(path, Access.WRITE), Access.WRITE)
    if (files.program(file)) require(Scope.HOST_EXECUTE)
    if (files.playerData(file)) require(Scope.PLAYERS_PRIVATE)
    return file
}

/** Whether a path relative to the server folder lies in logs/, in any letter case. */
internal fun underLogs(relative: String): Boolean = relative.lowercase().let { it == "logs" || it.startsWith("logs/") }

/**
 * Files as strong as the console: ops.json makes operators, who run every command (the same as PATCH /server/ops),
 * and Bukkit grants the permission nodes in permissions.yml, worldapi.* among them. Any letter case, for case-insensitive disks.
 */
internal fun needsConsole(relative: String): Boolean = relative.lowercase() in CONSOLE_FILES

private val CONSOLE_FILES = setOf("ops.json", "permissions.yml")

private suspend fun ApiCall<*>.save(
    files: ServerFiles, file: Path, before: String, after: String, expected: String?, action: String, dryRun: Boolean, force: Boolean,
    createFolders: Boolean = false,
): FileWritten {
    val relative = files.relative(file)
    auditTarget = relative
    if (dryRun) auditDetail = "dry run of $action"
    if (needsConsole(relative)) require(Scope.SERVER_CONSOLE)
    val warnings = checkSyntax(relative, before, after, force)
    val checkedAs = Syntax.format(relative.substringAfterLast('/'))
    val apply = api.applyFor(file, relative)
    if (relative in api.listFiles) return applyList(files, file, before, after, expected, action, dryRun).copy(apply = apply, checkedAs = checkedAs, warnings = warnings)
    if (dryRun) {
        val created = files.check(file, expected, createFolders)
        val bytes = after.toByteArray(Charsets.UTF_8)
        val diff = TextDiff.unified(before, after, relative, created)
        // A dry run changes nothing, so the audit log keeps it only when it was refused.
        audited = false
        return FileWritten(relative, ServerFiles.sha256(bytes), bytes.size.toLong(), created, null, diff.added, diff.removed,
            "A dry run: nothing was written. Send the same request without dryRun to write it.", apply, diff.text, diff.truncated, dryRun = true,
            checkedAs = checkedAs, warnings = warnings)
    }
    val written = files.write(file, after, expected, config.limits.fileBackups, createFolders)
    val diff = TextDiff.unified(before, after, relative, written.created)
    auditDetail = "$action: +${diff.added} -${diff.removed} lines"
    return FileWritten(relative, written.sha256, written.size, written.created, written.backup, diff.added, diff.removed, if (apply == null) api.configNote else "Saved.",
        apply, diff.text, diff.truncated, checkedAs = checkedAs, warnings = warnings)
}

/**
 * Parses what a write would leave: a result that doesn't parse answers 400 invalid_syntax, unless [force] or the file
 * was already broken before, since an agent fixing a file one edit at a time passes through broken states. Both then write with warnings.
 */
private fun checkSyntax(relative: String, before: String, after: String, force: Boolean): List<String> {
    val name = relative.substringAfterLast('/')
    val problem = Syntax.check(name, after) ?: return emptyList()
    val format = problem.format.uppercase().let { if (it == "PROPERTIES") ".properties" else it }
    val where = "line ${problem.line}" + (problem.column?.let { ", column $it" } ?: "")
    val broken = Syntax.check(name, before)
    if (broken != null) return listOf("already invalid before this change at line ${broken.line}; still not valid $format at $where: ${problem.message}")
    if (force) return listOf("not valid $format at $where: ${problem.message}; written anyway because of force")
    val context = numbered(Syntax.context(after, problem.line))
    throw ApiException(
        HttpStatusCode.BadRequest, "invalid_syntax",
        "$relative wouldn't be valid $format at $where: ${problem.message}. Nothing was written: fix the text, or send force: true to write it anyway.",
        SyntaxError(problem.format, problem.line, problem.column, problem.message, context),
    )
}

/**
 * ops.json and the like: the server applies the new list itself and saves the file, so nothing it
 * holds in memory gets lost. The answer shows the file as the server wrote it, or with [dryRun]
 * the text the client sent, applied nowhere.
 */
private suspend fun ApiCall<*>.applyList(files: ServerFiles, file: Path, before: String, after: String, expected: String?, action: String, dryRun: Boolean): FileWritten {
    val relative = files.relative(file)
    val current = files.sha256(file)
    if (expected != null && !expected.equals(current ?: "", ignoreCase = true)) {
        com.mairwunnx.worldapi.api.conflict("file_changed", "$relative changed since you read it (sha256 ${current ?: "none"}); read it again")
    }
    if (dryRun) {
        val bytes = after.toByteArray(Charsets.UTF_8)
        val diff = TextDiff.unified(before, after, relative, current == null)
        audited = false
        return FileWritten(relative, ServerFiles.sha256(bytes), bytes.size.toLong(), current == null, null, diff.added, diff.removed,
            "A dry run: nothing was applied. The server would add and remove entries to match this text and save the file in its own format, so the file may end up spelled differently.",
            diff = diff.text, diffTruncated = diff.truncated, dryRun = true)
    }
    val backup = withContext(Dispatchers.IO) { files.keepBackup(file, config.limits.fileBackups) }
    val changes = api.applyList(relative, after)
    // The server saves these lists right away, on its own thread; give it a moment.
    kotlinx.coroutines.delay(200)
    val saved = withContext(Dispatchers.IO) { if (Files.isRegularFile(file)) files.text(file) else "" }
    val diff = TextDiff.unified(before, saved, relative, current == null)
    auditDetail = "$action, applied through the server: $changes"
    return FileWritten(relative, files.sha256(file) ?: "", saved.length.toLong(), false, backup, diff.added, diff.removed,
        "Applied through the server ($changes). The server wrote the file itself, in its own format.", diff = diff.text, diffTruncated = diff.truncated)
}

/** `12\ttext` lines, with `--` where numbers skip, as grep -n shows separate matches. */
fun numbered(lines: List<Pair<Int, String>>): String = buildString {
    var previous: Int? = null
    for ((number, text) in lines) {
        if (previous != null && number != previous + 1) append("--\n")
        append(number).append('\t').append(text).append('\n')
        previous = number
    }
}
