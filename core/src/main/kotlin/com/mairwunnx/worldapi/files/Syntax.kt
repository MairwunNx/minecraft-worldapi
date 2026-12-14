package com.mairwunnx.worldapi.files

import com.typesafe.config.ConfigException
import com.typesafe.config.ConfigFactory
import com.typesafe.config.ConfigIncludeContext
import com.typesafe.config.ConfigIncluder
import com.typesafe.config.ConfigObject
import com.typesafe.config.ConfigParseOptions
import com.typesafe.config.ConfigSyntax
import it.krzeminski.snakeyaml.engine.kmp.api.LoadSettings
import it.krzeminski.snakeyaml.engine.kmp.api.lowlevel.Compose
import it.krzeminski.snakeyaml.engine.kmp.exceptions.MarkedYamlEngineException
import it.krzeminski.snakeyaml.engine.kmp.exceptions.YamlEngineException
import it.krzeminski.snakeyaml.engine.kmp.nodes.MappingNode
import it.krzeminski.snakeyaml.engine.kmp.nodes.Node
import it.krzeminski.snakeyaml.engine.kmp.nodes.ScalarNode
import it.krzeminski.snakeyaml.engine.kmp.nodes.SequenceNode
import kotlinx.serialization.json.Json
import org.tomlj.Toml
import java.util.IdentityHashMap

/**
 * Parses a config by its extension before WorldAPI writes it, so a broken file never reaches a plugin
 * that would refuse it or fall back to its defaults: YAML, JSON, HOCON, TOML, and the \u escapes of
 * .properties. Other files aren't checked.
 */
object Syntax {
    /** What's wrong and where, lines and columns from 1; HOCON's parser gives no column. */
    data class Problem(val format: String, val line: Int, val column: Int?, val message: String)

    /** The format a file is checked as, by its extension, or null when WorldAPI doesn't check it. */
    fun format(fileName: String): String? = when (fileName.substringAfterLast('.', "").lowercase()) {
        "yml", "yaml" -> "yaml"
        "json", "mcmeta" -> "json"
        "conf", "hocon" -> "hocon"
        "toml" -> "toml"
        "properties" -> "properties"
        else -> null
    }

    /** The first problem in [text], or null when it parses or its format isn't checked. A blank file always passes. */
    fun check(fileName: String, text: String): Problem? {
        if (text.isBlank()) return null
        val format = format(fileName) ?: return null
        val at = when (format) {
            "yaml" -> yaml(text)
            "json" -> json(text)
            "hocon" -> hocon(text)
            "toml" -> toml(text)
            else -> properties(text)
        } ?: return null
        return Problem(format, at.line, at.column, at.message)
    }

    /** Lines [around] the problem's line on each side, numbered as /files/read shows them. */
    fun context(text: String, line: Int, around: Int = 3): List<Pair<Int, String>> {
        val lines = text.split('\n').let { if (it.size > 1 && it.last().isEmpty()) it.dropLast(1) else it }
        val from = (line - around).coerceAtLeast(1)
        val to = (line + around).coerceAtMost(lines.size)
        return (from..to).map { it to lines[it - 1].removeSuffix("\r").let { s -> if (s.length > 500) s.take(500) + "…" else s } }
    }

    private data class At(val line: Int, val column: Int?, val message: String)

    // Big configs exist (a world's worth of homes), so no limit on size; aliases stay limited against alias bombs.
    private val yamlSettings = LoadSettings(codePointLimit = Int.MAX_VALUE)

    private fun yaml(text: String): At? = try {
        Compose(yamlSettings).composeAll(text).forEach { duplicateKey(it, IdentityHashMap())?.let { found -> return found } }
        null
    } catch (error: MarkedYamlEngineException) {
        val mark = error.problemMark ?: error.contextMark
        val message = listOfNotNull(error.context, error.problem).joinToString(": ").ifEmpty { error.message ?: "invalid YAML" }
        val line = (mark?.line ?: 0) + 1
        // A tab deeper in the indent reads as a stray block, and the parser doesn't say why; the agent needs the why.
        val indent = text.lineSequence().elementAtOrNull(line - 1)?.takeWhile { it == ' ' || it == '\t' }.orEmpty()
        if ('\t' in indent && "TAB" !in message) At(line, indent.indexOf('\t') + 1, "$message (the line is indented with a tab, and YAML indents with spaces only)")
        else At(line, (mark?.column ?: 0) + 1, message)
    } catch (error: YamlEngineException) {
        At(1, 1, error.message ?: "invalid YAML")
    }

    /** A key given twice in one mapping: plugins keep the last one silently, which is rarely what anyone meant. */
    private fun duplicateKey(node: Node, seen: IdentityHashMap<Node, Unit>): At? {
        if (seen.put(node, Unit) != null) return null
        when (node) {
            is MappingNode -> {
                val keys = HashMap<String, Int>()
                for (tuple in node.value) {
                    val key = tuple.keyNode as? ScalarNode
                    if (key != null && key.value != "<<") {
                        val line = (key.startMark?.line ?: 0) + 1
                        val previous = keys.putIfAbsent(key.value, line)
                        if (previous != null) return At(line, (key.startMark?.column ?: 0) + 1, "duplicate key \"${key.value}\", first given at line $previous")
                    }
                    duplicateKey(tuple.keyNode, seen)?.let { return it }
                    duplicateKey(tuple.valueNode, seen)?.let { return it }
                }
            }
            is SequenceNode -> node.value.forEach { child -> duplicateKey(child, seen)?.let { return it } }
            else -> {}
        }
        return null
    }

    private val offset = Regex("""at offset (\d+)""")

    private fun json(text: String): At? = try {
        Json.parseToJsonElement(text).let { null }
    } catch (error: Exception) {
        val message = error.message.orEmpty()
        var at = offset.find(message)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, text.length) ?: 0
        // The parser stops past a trailing comma, at the closing bracket; the comma is what to fix.
        if ("Trailing comma" in message) at = text.lastIndexOf(',', at).coerceAtLeast(0)
        val line = text.substring(0, at).count { it == '\n' } + 1
        val column = at - (text.lastIndexOf('\n', at - 1) + 1) + 1
        // kotlinx.serialization says "Unexpected JSON token at offset 11: Trailing comma … at path: $", then hints and the input.
        val first = message.lineSequence().first().substringAfter(": ").substringBefore(" at path:").ifBlank { "invalid JSON" }
        At(line, column, first)
    }

    /** `include` reads no other file here: the check is of this text alone. */
    private object NoIncludes : ConfigIncluder {
        override fun withFallback(fallback: ConfigIncluder): ConfigIncluder = this
        override fun include(context: ConfigIncludeContext, what: String): ConfigObject = ConfigFactory.empty().root()
    }

    private fun hocon(text: String): At? = try {
        ConfigFactory.parseString(text, ConfigParseOptions.defaults().setSyntax(ConfigSyntax.CONF).setOriginDescription("hocon").setIncluder(NoIncludes))
        null
    } catch (error: ConfigException) {
        val origin = error.origin()
        val prefix = origin?.description()?.let { "$it: " }.orEmpty()
        At(origin?.lineNumber()?.takeIf { it > 0 } ?: 1, null, error.message.orEmpty().removePrefix(prefix).ifBlank { "invalid HOCON" })
    }

    private fun toml(text: String): At? {
        val error = Toml.parse(text).errors().firstOrNull() ?: return null
        val position = error.position()
        return At(position?.line() ?: 1, position?.column(), error.message ?: "invalid TOML")
    }

    /**
     * java.util.Properties refuses only a broken \u escape, and it refuses the whole file, so that is the one check:
     * four hex digits after every \u outside comments.
     */
    private fun properties(text: String): At? {
        var continued = false
        text.split('\n').forEachIndexed { index, raw ->
            val line = raw.removeSuffix("\r")
            val trimmed = line.trimStart()
            val comment = !continued && (trimmed.startsWith("#") || trimmed.startsWith("!"))
            var i = 0
            var escaped = false
            while (i < line.length) {
                val char = line[i]
                if (escaped) {
                    if (char == 'u' && !comment) {
                        val digits = line.substring(i + 1, minOf(i + 5, line.length))
                        if (digits.length < 4 || !digits.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                            return At(index + 1, i, "malformed \\uxxxx escape: \\u needs four hex digits")
                        }
                    }
                    escaped = false
                } else if (char == '\\') {
                    escaped = true
                }
                i++
            }
            // A line ending in an odd number of backslashes goes on in the next one, which then can't be a comment.
            continued = !comment && escaped
        }
        return null
    }
}
