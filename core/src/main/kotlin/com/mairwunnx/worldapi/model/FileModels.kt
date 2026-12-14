package com.mairwunnx.worldapi.model

import com.mairwunnx.worldapi.api.ErrorDetail
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class FileList(
    /** The folder, relative to the server folder; empty for the server folder itself. */
    val path: String,
    val entries: List<FileEntry>,
    /** More entries than this page holds; `nextCursor` reads on. */
    val truncated: Boolean,
    /** The `cursor` for the next page, absent on the last one. */
    val nextCursor: String? = null,
)

@Serializable
data class FileEntry(
    val name: String,
    /** Relative to the server folder, as the other /files endpoints take it. */
    val path: String,
    val directory: Boolean,
    val size: Long? = null,
    val modified: String,
    /** Whether /files/read may read it, and /files/write and the like change it, with the right permissions. */
    val readable: Boolean,
    val writable: Boolean,
    /** Why it can't be written, when it can't. */
    val readOnlyReason: String? = null,
    /** How deep below the listed folder it lies: 1 for what the folder itself holds. */
    val depth: Int = 1,
    /** A folder too big to open within the tree: what it holds instead of its entries. */
    val collapsed: FolderSummary? = null,
)

/** What a folder holds, counted without listing it. */
@Serializable
data class FolderSummary(
    /** Files inside, at any depth; with `pattern`, the matching ones. */
    val files: Int,
    /** Folders inside, at any depth; with `pattern`, the ones holding a match. */
    val folders: Int,
    /** The files' size in bytes. */
    val size: Long,
    /** Counting ran out of time: every number here is a lower bound. */
    val sizeAtLeast: Boolean,
    /** The three most common extensions, without the dot, most files first. */
    val extensions: List<ExtensionCount>,
)

@Serializable
data class ExtensionCount(val extension: String, val files: Int)

@Serializable
data class FileSearch(
    /** Where the search started, relative to the server folder; empty for the server folder itself. */
    val path: String,
    /** Matching files by path; with grep, only files with a match. */
    val files: List<FoundFile>,
    /** Files looked at. */
    val scanned: Int,
    /** Files a grep didn't read: binaries, files over limits.searchFileBytes, and gzip logs not asked for. */
    val skipped: Int = 0,
    /** What ended the search early: `limit`, `files`, `bytes`, or `time`. The answer then holds what was found until then. */
    val truncated: String? = null,
    /** How to get the rest, when truncated. */
    val hint: String? = null,
)

@Serializable
data class FoundFile(
    val path: String,
    val size: Long,
    val modified: String,
    /** With grep: the matching lines shown, or with filesOnly every matching line in the file. */
    val matches: Int? = null,
    /** With grep and without filesOnly: matches and the context lines around them. */
    val lines: List<FoundLine>? = null,
)

@Serializable
data class FoundLine(
    /** The line's number, as /files/read counts it for `offset`. */
    val line: Int,
    /** The line, cut to 500 characters around the match with `…` where text was left out. */
    val text: String,
    /** False for a context line. */
    val match: Boolean,
)

@Serializable
data class FileContent(
    val path: String,
    /** Numbered lines, `<number>\t<text>`, as an editor shows them; `--` marks skipped lines between grep matches. */
    val content: String,
    /** Lines in the whole file. */
    val totalLines: Int,
    /** Lines returned. */
    val lines: Int,
    /** Pass as `offset` to read on; absent when nothing is left. */
    val nextOffset: Int? = null,
    /** Lines cut at the length limit; read a narrower range or grep to see them. */
    val cutLines: Int = 0,
    /** With grep: matching lines in the file from `offset` on. */
    val matches: Int? = null,
    val size: Long,
    val modified: String,
    /** Of the file's bytes; send it back as `expectedSha256` so a write fails if the file changed meanwhile. Absent for gzip logs. */
    val sha256: String? = null,
    /** `snbt` when WorldAPI turned the game's NBT file (.dat, .dat_old, .nbt) into SNBT text; absent for a text file. */
    val format: String? = null,
    /** Whether the write endpoints accept it, given the caller's permissions too. */
    val writable: Boolean = false,
    val readOnlyReason: String? = null,
)

@Serializable
data class FileWrite(
    val path: String,
    val content: String,
    /** The sha256 from /files/read; the write fails with 409 if the file changed since. Leave it out to create a file. */
    val expectedSha256: String? = null,
    /** Check everything and answer with the diff, writing nothing. */
    val dryRun: Boolean = false,
    /** Write even when the result doesn't parse as its format (a template, a draft); the answer then carries warnings. */
    val force: Boolean = false,
    /** Make the folders on the way to a new file instead of answering folder_not_found. */
    val createFolders: Boolean = false,
)

@Serializable
data class FileEdit(
    val path: String,
    val edits: List<TextEdit>,
    val expectedSha256: String? = null,
    /** Check everything and answer with the diff, writing nothing. */
    val dryRun: Boolean = false,
    /** Write even when the result doesn't parse as its format (a template, a draft); the answer then carries warnings. */
    val force: Boolean = false,
)

@Serializable
data class TextEdit(
    /** Exact text to find, spaces and line breaks included; it must appear once unless replaceAll. Line numbers copied from /files/read are left out when the text without them appears once. */
    val oldText: String,
    val newText: String,
    val replaceAll: Boolean = false,
)

@Serializable
data class FileSet(
    val path: String,
    /** Dotted paths to new values, such as `{"chunks.auto-save-interval": 6000}`; null removes the key. */
    val values: Map<String, JsonElement>,
    val expectedSha256: String? = null,
    /** Check everything and answer with the diff, writing nothing. */
    val dryRun: Boolean = false,
    /** Write even when the result doesn't parse as its format (a template, a draft); the answer then carries warnings. */
    val force: Boolean = false,
)

@Serializable
data class FileWritten(
    val path: String,
    /** Of the file as written, or with dryRun as it would be. */
    val sha256: String,
    val size: Long,
    val created: Boolean,
    /** The previous version, under WorldAPI's backups folder; absent for a new file and a dry run. */
    val backup: String? = null,
    /** Lines added and removed, counted from the whole diff. */
    val added: Int,
    val removed: Int,
    /** What WorldAPI did; for a file `apply` doesn't cover, when the change may take effect. */
    val note: String,
    /** What the change needs to take effect: nothing, a console command, or a restart. Absent when no rule knows the file; `note` then says what it can. */
    val apply: ApplyChange? = null,
    /**
     * What changed, as `diff -u` prints it: `---` and `+++` lines, then hunks under `@@ -a,b +c,d @@` with 3 unchanged lines around
     * each change. Empty when nothing changed.
     */
    val diff: String = "",
    /** The diff was longer than 8 KiB and stops at a line; read the file to see the rest. */
    val diffTruncated: Boolean = false,
    /** Nothing was written: the answer shows what the write would do. */
    val dryRun: Boolean = false,
    /** The format WorldAPI parsed the result as before writing it (`yaml`, `json`, `hocon`, `toml`, `properties`); absent for files it doesn't check. */
    val checkedAs: String? = null,
    /**
     * What was written despite a problem: a result that doesn't parse, written with force or into a file already broken before.
     * Also what WorldAPI fixed in the request, such as line numbers left out of an edit.
     */
    val warnings: List<String> = emptyList(),
)

/** What PUT /files/upload and POST /files/fetch did. */
@Serializable
data class FileUploaded(
    /** The file, or with extract the folder the zip went into. */
    val path: String,
    /** Of the bytes received: the file, or the zip itself with extract. */
    val sha256: String,
    /** Bytes received. */
    val size: Long,
    /** The file or folder is new. */
    val created: Boolean,
    /** The upload was text, valid UTF-8 of up to limits.maxBackupBytes, so it went through the same checks as /files/write: the syntax, the backup, the diff. */
    val text: Boolean,
    /** The previous version of a text file, under WorldAPI's backups folder. A binary file is replaced without a copy. */
    val backup: String? = null,
    /** What WorldAPI did, and when the change takes effect. */
    val note: String,
    /** What the change needs to take effect: nothing, a console command, or a restart, such as for a plugin's jar. */
    val apply: ApplyChange? = null,
    /** For text, the change as `diff -u` prints it, as /files/write answers. */
    val diff: String = "",
    val diffTruncated: Boolean = false,
    /** Nothing was written: the answer shows what the upload would do. */
    val dryRun: Boolean = false,
    /** The format WorldAPI parsed a text file as before writing it; absent for files it doesn't check. */
    val checkedAs: String? = null,
    val warnings: List<String> = emptyList(),
    /** With extract: what the zip unpacked to. */
    val extracted: Extracted? = null,
    /** With POST /files/fetch: where the file came from, after redirects, and the type the source gave it. */
    val source: FetchSource? = null,
)

@Serializable
data class Extracted(
    val files: Int,
    /** Folders made. */
    val folders: Int,
    /** Bytes unpacked; with dryRun, what the zip says they come to. */
    val bytes: Long,
    /** Files that were there and got replaced. */
    val replaced: List<String>,
    /** Where the text of the replaced files went, under WorldAPI's backups folder. */
    val backups: List<String> = emptyList(),
    /** The files unpacked, relative to the server folder; the first 1000. */
    val paths: List<String>,
)

@Serializable
data class FetchSource(
    /** The address the file came from, after redirects, without its query. */
    val url: String,
    /** The Content-Type the source sent. */
    val contentType: String? = null,
)

@Serializable
data class FileFetch(
    /** An http:// or https:// address (https:// alone with files.fetch.httpsOnly); one on this machine or a private network, or a redirect to one, is refused unless files.fetch.privateAddresses. */
    val url: String,
    /** Where the file goes, relative to the server folder; with extract, the folder the zip unpacks into. */
    val path: String,
    /** Replace a file that's there; without it, 409 file_exists. */
    val overwrite: Boolean = false,
    /** The SHA-256 the file must have, in hex; a file that doesn't match is thrown away. */
    val sha256: String? = null,
    /** The sha256 of the file there now, from /files/read; the fetch fails with 409 if it changed. */
    val expectedSha256: String? = null,
    /** Make the folders on the way to path. */
    val createFolders: Boolean = false,
    /** The file is a zip: unpack it into the folder path. */
    val extract: Boolean = false,
    /** Write a text config even when it doesn't parse. */
    val force: Boolean = false,
)

@Serializable
data class FileOperations(
    /** Run in order, 1 to 50; the first that fails stops the rest. */
    val operations: List<FileOperation>,
)

@Serializable
data class FileOperation(
    val op: FileOp,
    /** The file or folder, relative to the server folder. */
    val path: String,
    /** For move and copy: the new path itself, not a folder to put it in. A rename is a move within the same folder. */
    val to: String? = null,
    /** For move and copy: replace a file already at `to`; a folder there is never replaced. */
    val overwrite: Boolean = false,
    /** For delete: required to delete a folder with everything inside. */
    val recursive: Boolean = false,
)

@Serializable
enum class FileOp {
    @SerialName("move") MOVE,
    @SerialName("copy") COPY,
    @SerialName("delete") DELETE,
    @SerialName("mkdir") MKDIR,
}

@Serializable
data class FileOperationsDone(
    /** What ran, in order. */
    val ran: List<FileOperationDone>,
    /** The operation that failed, with its error; absent when every one ran. */
    val failed: FileOperationFailed? = null,
    /** What didn't run because one before it failed. */
    val notRun: List<FileOperation> = emptyList(),
)

@Serializable
data class FileOperationDone(
    val op: FileOp,
    val path: String,
    val to: String? = null,
    /** Files and folders it moved, copied, deleted, or made, the top one included, and the files' bytes. */
    val files: Int,
    val folders: Int,
    val bytes: Long,
    /** For mkdir: false when the folder was there already. */
    val created: Boolean? = null,
    /** Under WorldAPI's backups folder: the text of the deleted file, or of the file a move or a copy replaced. */
    val backup: String? = null,
    /** Something went for good with no backup: a folder, a binary file, or a file over limits.maxBackupBytes. */
    val permanent: Boolean = false,
    /** What the change needs to take effect, when a rule knows the files: a plugin's or a mod's, a data pack. */
    val apply: ApplyChange? = null,
    val note: String,
)

@Serializable
data class FileOperationFailed(
    val op: FileOp,
    val path: String,
    val to: String? = null,
    /** The HTTP status the operation alone would have answered. */
    val status: Int,
    val error: ErrorDetail,
)

/** How a written file takes effect. WorldAPI runs nothing itself: the agent or the person decides. */
@Serializable
data class ApplyChange(
    /** `none`: the server already uses the change; `command`: run [command] through POST /server/commands; `restart`: restart the server. */
    val how: ApplyHow,
    /** The console command for `command`, without a slash, such as `minecraft:reload`. */
    val command: String? = null,
    /** Why, in a sentence. */
    val reason: String,
)

@Serializable
enum class ApplyHow {
    @SerialName("none") NONE,
    @SerialName("command") COMMAND,
    @SerialName("restart") RESTART,
}

@Serializable
data class ConfigFiles(
    /** The server's own configs that exist here, as paths for /files. */
    val server: List<String>,
    /** Each plugin's config files. */
    val plugins: Map<String, List<String>>,
)
