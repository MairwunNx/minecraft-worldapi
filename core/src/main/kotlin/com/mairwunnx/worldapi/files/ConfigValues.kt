package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.api.EditProblem
import com.mairwunnx.worldapi.api.badRequest
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Sets values in a config by dotted path, keeping what a person wrote around them: YAML through the
 * platform's [Yaml] with comments kept, `.properties` line by line, JSON as a tree. A null value
 * removes the key.
 */
object ConfigValues {
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    /** Sets dotted keys in a YAML document, comments kept; each platform has its own. */
    fun interface Yaml {
        fun set(text: String, values: Map<String, JsonElement>): String
    }

    fun set(fileName: String, text: String, values: Map<String, JsonElement>, yaml: Yaml): String {
        if (values.isEmpty()) badRequest("values is empty")
        values.keys.forEach { if (it.isBlank() || it.startsWith('.') || it.endsWith('.') || ".." in it) badRequest("\"$it\" isn't a dotted path") }
        return when (fileName.substringAfterLast('.').lowercase()) {
            "yml", "yaml" -> yaml.set(text, values)
            "properties" -> properties(text, values)
            "json" -> json(text, values)
            else -> badRequest("Setting values works for YAML, .properties, and JSON; edit $fileName with /files/edit", "unsupported_format")
        }
    }

    /** Replaces `key=value` lines in place and appends new keys, so comments and order stay. */
    private fun properties(text: String, values: Map<String, JsonElement>): String {
        val lines = text.lines().toMutableList()
        if (lines.lastOrNull() == "") lines.removeAt(lines.lastIndex)
        values.forEach { (key, value) ->
            if (value is JsonObject || value is JsonArray) badRequest("$key: .properties values are plain text, numbers, or booleans")
            val index = lines.indexOfFirst { line ->
                val trimmed = line.trimStart()
                !trimmed.startsWith("#") && !trimmed.startsWith("!") && trimmed.split('=', ':', limit = 2).first().trim() == key
            }
            val plain = (value as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
            when {
                plain == null && index >= 0 -> lines.removeAt(index)
                plain == null -> {}
                index >= 0 -> lines[index] = "$key=${escape(plain)}"
                else -> lines += "$key=${escape(plain)}"
            }
        }
        return lines.joinToString("\n", postfix = "\n")
    }

    private fun escape(value: String) = value.replace("\\", "\\\\").replace("\n", "\\n")

    private fun json(text: String, values: Map<String, JsonElement>): String {
        val root = runCatching { Json.parseToJsonElement(text.ifBlank { "{}" }) }.getOrElse { badRequest("The file isn't valid JSON: ${it.message}", "invalid_file") }
        if (root !is JsonObject) badRequest("Setting values needs a JSON object at the top; edit the file with /files/edit")
        var result: JsonObject = root
        values.forEach { (path, value) -> result = put(result, path.split('.'), value) }
        return pretty.encodeToString(JsonObject.serializer(), result) + "\n"
    }

    private fun put(node: JsonObject, path: List<String>, value: JsonElement): JsonObject {
        val key = path.first()
        val map = LinkedHashMap(node)
        if (path.size == 1) {
            if (value is JsonNull) map.remove(key) else map[key] = value
        } else {
            val child = map[key] as? JsonObject ?: JsonObject(emptyMap())
            map[key] = put(child, path.drop(1), value)
        }
        return JsonObject(map)
    }


    /** What [edit] leaves, and what it noticed on the way, such as line numbers it left out. */
    data class Edited(val text: String, val notes: List<String> = emptyList())

    /**
     * Applies exact text replacements in order, all or none; each must match once unless [Edit.replaceAll]. oldText copied
     * from /files/read with its line numbers still matches when the text without them appears once. An edit that misses
     * answers with the closest text and what differs ([EditHints]); one that matches more than once, with the lines it starts on.
     */
    fun edit(text: String, edits: List<Edit>): Edited {
        if (edits.isEmpty()) badRequest("edits is empty")
        // /files/read shows lines without their \r, so edits come with \n; a CRLF file gets them back.
        if ("\r\n" in text) {
            val edited = edit(text.replace("\r\n", "\n"), edits.map { it.copy(oldText = it.oldText.replace("\r\n", "\n"), newText = it.newText.replace("\r\n", "\n")) })
            return edited.copy(text = edited.text.replace("\n", "\r\n"))
        }
        var result = text
        val notes = mutableListOf<String>()
        edits.forEachIndexed { index, edit ->
            val name = "edits[${index}]"
            val after = when {
                edits.size == 1 -> ""
                index == 0 -> " None of the ${edits.size} edits was applied: they apply all or none."
                else -> " None of the ${edits.size} edits was applied: they apply all or none. ${name} was looked for in the text the edits before it would leave, and line numbers here count in that text."
            }
            fun fail(code: String, message: String, problem: EditProblem? = null, tail: String = ""): Nothing =
                throw ApiException(HttpStatusCode.BadRequest, code, message + after + tail, edit = problem)
            if (edit.oldText.isEmpty()) fail("invalid_request", "${name}.oldText is empty; to write a whole file use PUT /files/write")
            var old = edit.oldText
            var new = edit.newText
            var count = occurrences(result, old)
            var numbered = false
            if (count == 0) {
                withoutNumbers(old)?.let { bare ->
                    numbered = true
                    old = bare
                    count = occurrences(result, bare)
                    if (count == 1) {
                        new = new.split('\n').joinToString("\n") { NUMBER.replaceFirst(it, "") }
                        notes += "${name}: left out the line numbers oldText and newText were copied with from /files/read"
                    }
                }
            }
            if (old == new) fail("invalid_request", "${name} changes nothing")
            val without = if (numbered) " even without the line numbers it was copied with" else ""
            when {
                count == 0 -> {
                    val hint = EditHints.explain(result, old)
                    val problem = EditProblem(index, (if (numbered) listOf("line_numbers") else emptyList()) + hint.reasons, hint.first, hint.last, hint.closest)
                    if (hint.closest == null) {
                        fail("edit_not_found", "${name}.oldText isn't in the file${without}, and the file ${hint.explanation}. Read it again and copy the text exactly, spaces included.", problem)
                    }
                    val lines = if (hint.first == hint.last) "Line ${hint.first} comes" else "Lines ${hint.first}–${hint.last} come"
                    fail(
                        "edit_not_found",
                        "${name}.oldText isn't in the file${without}. ${lines} closest, but the file ${hint.explanation}.",
                        problem,
                        " Copy oldText from these lines without their numbers:\n${hint.closest}",
                    )
                }
                count > 1 && (!edit.replaceAll || numbered) -> {
                    val starts = lineStarts(result, old)
                    val shown = starts.joinToString(", ") + if (count > starts.size) ", …" else ""
                    val fix = if (numbered) "add a line around it" else "add a line around it to make it unique, or set replaceAll"
                    fail("edit_not_unique", "${name}.oldText${without} appears ${count} times, starting on lines ${shown}; ${fix}.", EditProblem(index, lines = starts, count = count))
                }
            }
            result = if (edit.replaceAll && !numbered) result.replace(old, new) else result.replaceFirst(old, new)
        }
        return Edited(result, notes)
    }

    /** `12\t` at a line's start, as /files/read numbers lines, and `   12\t` as `cat -n` does. */
    private val NUMBER = Regex("""^[ \t]*\d+\t""")

    /** [text] without its line numbers, when every line has one; a line break at the end may stand alone. */
    private fun withoutNumbers(text: String): String? {
        val lines = text.split('\n')
        val body = if (lines.size > 1 && lines.last().isEmpty()) lines.dropLast(1) else lines
        if (body.any { !NUMBER.containsMatchIn(it) }) return null
        return lines.joinToString("\n") { NUMBER.replaceFirst(it, "") }
    }

    /** The lines, from 1, where the first 20 matches of [part] start. */
    private fun lineStarts(text: String, part: String): List<Int> {
        val starts = mutableListOf<Int>()
        var line = 1
        var scanned = 0
        var from = text.indexOf(part)
        while (from >= 0 && starts.size < 20) {
            for (i in scanned until from) if (text[i] == '\n') line++
            scanned = from
            starts += line
            from = text.indexOf(part, from + part.length)
        }
        return starts
    }

    private fun occurrences(text: String, part: String): Int {
        var count = 0
        var from = text.indexOf(part)
        while (from >= 0) {
            count++
            from = text.indexOf(part, from + part.length)
        }
        return count
    }

    data class Edit(val oldText: String, val newText: String, val replaceAll: Boolean)
}
