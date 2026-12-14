package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.stats.Nbt
import com.mairwunnx.worldapi.stats.NbtList
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import kotlin.io.path.name

/**
 * NBT files as SNBT, the text the game's commands and `.snbt` structures use, so a client reads level.dat, playerdata,
 * and structures as lines. Compounds and lists open one entry per line, indented like the game's own printer, but one
 * short enough for a line stays on it, so a grep finds an item with its slot and count. Long arrays wrap.
 */
object Snbt {
    /** Extensions of the game's NBT files: level.dat and its _old, playerdata, data/, and structures. */
    private val EXTENSIONS = setOf("dat", "dat_old", "nbt")

    /** Unpacked bytes one file may hold: a structure is a few MiB at most, and the tags it reads into take several times that in memory. */
    const val MAX_BYTES = 16L shl 20

    private const val INDENT = "    "
    private const val WIDTH = 100
    private const val MAX_DEPTH = 512
    private val BARE_KEY = Regex("[A-Za-z0-9._+-]+")

    /** Whether a file's name says it may be NBT; only its bytes tell for sure. */
    fun named(path: Path): Boolean = path.name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** More than [MAX_BYTES] once unpacked, or a length that claims so. */
    object TooLarge : RuntimeException(null, null, false, false)

    /**
     * The root tag of an NBT file, gzipped or not, as [Nbt.read] gives tags. Throws [TooLarge] past [maxBytes] unpacked,
     * and an [java.io.IOException] or [IllegalArgumentException] for bytes that aren't NBT.
     */
    fun read(path: Path, maxBytes: Long = MAX_BYTES): Any = BufferedInputStream(Files.newInputStream(path), 65_536).use { raw ->
        raw.mark(2)
        val gzip = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        val limited = Limited(if (gzip) GZIPInputStream(raw, 65_536) else raw, maxBytes)
        val input = DataInputStream(limited)
        val type = input.readUnsignedByte()
        require(type in 1..12) { "The file doesn't start with an NBT tag" }
        input.readUTF()
        tag(input, limited, type, 0)
    }

    /** Like [Nbt.read], but a length past what's left of the limit stops before it allocates, so a broken file can't fill memory. */
    private fun tag(input: DataInputStream, limited: Limited, type: Int, depth: Int): Any {
        require(depth < MAX_DEPTH) { "NBT nested too deep" }
        fun length(each: Int): Int {
            val length = input.readInt()
            require(length >= 0) { "Negative NBT length" }
            if (length.toLong() * each > limited.left) throw TooLarge
            return length
        }
        return when (type) {
            1 -> input.readByte()
            2 -> input.readShort()
            Nbt.INT -> input.readInt()
            4 -> input.readLong()
            5 -> input.readFloat()
            6 -> input.readDouble()
            7 -> ByteArray(length(1)).also(input::readFully)
            Nbt.STRING -> input.readUTF()
            Nbt.LIST -> {
                val element = input.readByte().toInt()
                val length = length(1)
                require(length == 0 || element in 1..12) { "Unknown NBT tag $element" }
                NbtList(element, List(length) { tag(input, limited, element, depth + 1) })
            }
            Nbt.COMPOUND -> linkedMapOf<String, Any>().also { map ->
                while (true) {
                    val inner = input.readByte().toInt()
                    if (inner == Nbt.END) break
                    require(inner in 1..12) { "Unknown NBT tag $inner" }
                    map[input.readUTF()] = tag(input, limited, inner, depth + 1)
                }
            }
            Nbt.INT_ARRAY -> IntArray(length(4)) { input.readInt() }
            12 -> LongArray(length(8)) { input.readLong() }
            else -> throw IllegalArgumentException("Unknown NBT tag $type")
        }
    }

    /** Counts what passes, and throws [TooLarge] past [left]. */
    private class Limited(input: InputStream, var left: Long) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0 && --left < 0) throw TooLarge }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it > 0) {
                left -= it
                if (left < 0) throw TooLarge
            }
        }

        override fun skip(n: Long): Long = super.skip(n).also { left -= it }
    }

    /** [value] as SNBT, a line at a time: the lines are made as they're read, so a big structure never sits in memory as text. */
    fun lines(value: Any): Sequence<String> = sequence { emit(value, "", "", "", open = true) }

    /** Writes [value] after [prefix] and before [suffix]: on one line when it fits and isn't the file's root compound ([open]), else opened. */
    private suspend fun SequenceScope<String>.emit(value: Any, indent: String, prefix: String, suffix: String, open: Boolean = false) {
        if (!(open && value is Map<*, *> && value.isNotEmpty())) inline(value, WIDTH - indent.length - prefix.length - suffix.length)?.let {
            yield(indent + prefix + it + suffix)
            return
        }
        val inner = indent + INDENT
        when (value) {
            is Map<*, *> -> {
                yield("$indent$prefix{")
                var left = value.size
                for ((key, item) in value) emit(item!!, inner, key(key as String) + ": ", if (--left > 0) "," else "")
                yield("$indent}$suffix")
            }
            is NbtList -> if (value.type == Nbt.COMPOUND || value.type == Nbt.LIST || value.type in ARRAYS) {
                yield("$indent$prefix[")
                var left = value.items.size
                for (item in value.items) emit(item, inner, "", if (--left > 0) "," else "")
                yield("$indent]$suffix")
            } else {
                wrap(value.items.map(::scalar), "$indent$prefix[", inner, "$indent]$suffix")
            }
            is ByteArray -> wrap(value.map { "${it}b" }, "$indent$prefix[B;", inner, "$indent]$suffix")
            is IntArray -> wrap(value.map(Int::toString), "$indent$prefix[I;", inner, "$indent]$suffix")
            is LongArray -> wrap(value.map { "${it}L" }, "$indent$prefix[L;", inner, "$indent]$suffix")
            else -> yield(indent + prefix + scalar(value) + suffix)
        }
    }

    /** Items on lines of about [WIDTH] characters between [open] and [close]. */
    private suspend fun SequenceScope<String>.wrap(items: List<String>, open: String, indent: String, close: String) {
        yield(open)
        val line = StringBuilder(indent)
        for ((index, item) in items.withIndex()) {
            if (line.length > indent.length && line.length + item.length + 2 > WIDTH) {
                yield(line.toString().trimEnd())
                line.setLength(0)
                line.append(indent)
            }
            line.append(item)
            if (index < items.size - 1) line.append(", ")
        }
        if (line.length > indent.length) yield(line.toString().trimEnd())
        yield(close)
    }

    private val ARRAYS = setOf(7, Nbt.INT_ARRAY, 12)

    /** [value] on one line, or null once it passes [budget] characters. */
    private fun inline(value: Any, budget: Int): String? {
        val out = StringBuilder()
        return if (inline(value, out, budget)) out.toString() else null
    }

    private fun inline(value: Any, out: StringBuilder, budget: Int): Boolean {
        fun items(open: String, items: Iterator<Any>, each: (Any) -> Boolean): Boolean {
            out.append(open)
            var first = true
            for (item in items) {
                if (!first) out.append(", ")
                first = false
                if (!each(item) || out.length > budget) return false
            }
            out.append(']')
            return out.length <= budget
        }
        when (value) {
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(", ")
                    first = false
                    out.append(key(key as String)).append(": ")
                    if (out.length > budget || !inline(item!!, out, budget)) return false
                }
                out.append('}')
            }
            is NbtList -> return items("[", value.items.iterator()) { inline(it, out, budget) }
            is ByteArray -> return items("[B; ", value.iterator()) { out.append(it).append('b'); true }
            is IntArray -> return items("[I; ", value.iterator()) { out.append(it); true }
            is LongArray -> return items("[L; ", value.iterator()) { out.append(it).append('L'); true }
            else -> out.append(scalar(value))
        }
        return out.length <= budget
    }

    private fun scalar(value: Any): String = when (value) {
        is Byte -> "${value}b"
        is Short -> "${value}s"
        is Int -> value.toString()
        is Long -> "${value}L"
        is Float -> "${value}f"
        is Double -> "${value}d"
        is String -> quote(value)
        else -> error("Not an NBT value: ${value::class}")
    }

    private fun key(name: String): String = if (BARE_KEY.matches(name)) name else quote(name)

    /** A string in double quotes, escaped as SNBT reads it back. */
    fun quote(text: String): String = buildString(text.length + 2) {
        append('"')
        for (char in text) when {
            char == '"' -> append("\\\"")
            char == '\\' -> append("\\\\")
            char == '\n' -> append("\\n")
            char == '\r' -> append("\\r")
            char == '\t' -> append("\\t")
            char < ' ' -> append("\\u%04x".format(char.code))
            else -> append(char)
        }
        append('"')
    }
}
