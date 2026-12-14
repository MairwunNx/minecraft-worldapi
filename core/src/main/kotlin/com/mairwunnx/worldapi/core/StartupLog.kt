package com.mairwunnx.worldapi.core

import com.mairwunnx.worldapi.model.StartupLine
import com.mairwunnx.worldapi.model.StartupSource
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * Warnings and errors the server logged while it loaded, by who logged them, from logs/latest.log: the console WorldAPI
 * reads starts with WorldAPI, too late for what broke before it. Only warnings and errors count, so chat, which the
 * game logs as info, never gets in. Each line goes through [clean], which blanks tokens.
 */
object StartupLog {
    /** First lines kept per source and level. */
    const val FIRST = 5

    /** Lines read at most, so a huge log never stalls the answer. */
    private const val MAX_LINES = 500_000

    private const val MAX_MESSAGE = 500

    /**
     * `[19:41:25] [Server thread/WARN]: [Plugin] text` on Paper and Fabric, `[14Dec2026 19:41:25.123] [main/WARN] [net.minecraft.Foo/]: text`
     * on NeoForge, and `[19:41:25] [main/WARN] (Logger) text` where a loader names the logger in parentheses.
     */
    private val HEAD = Regex("""^\[([^\]]+)] \[([^\]]*)/([A-Za-z]+)](?: \(([^)]*)\)| \[([^\]]*)])?:? ?(.*)$""")
    private val SOURCE = Regex("""^\[([^\]\s][^\]]{0,63})] ?(.*)$""")

    /** Where a dedicated server says it finished loading: `Done (3.214s)! For help, type "help"`. */
    private val DONE = Regex("""Done \([\d.,]+s\)!""")

    /** Where the server under a singleplayer world starts; the log before it is the game's and earlier worlds'. */
    private const val INTEGRATED = "Starting integrated minecraft server"

    class Report(val read: Boolean, val sources: List<StartupSource>)

    /**
     * Reads [file] up to [until] bytes (the whole file when null) and through the line that says the server is done.
     * In singleplayer ([integrated]) it starts at the last integrated server's start before that.
     */
    fun read(file: Path, until: Long?, integrated: Boolean, clean: (String) -> String): Report {
        if (!Files.isRegularFile(file)) return Report(false, emptyList())
        val lines = runCatching {
            Files.newInputStream(file).use { input ->
                val limited = if (until != null) BoundedStream(input, until) else input
                limited.bufferedReader(Charsets.UTF_8).useLines { it.take(MAX_LINES).toList() }
            }
        }.getOrElse { return Report(false, emptyList()) }
        return Report(true, parse(lines, integrated, clean))
    }

    fun parse(lines: List<String>, integrated: Boolean, clean: (String) -> String): List<StartupSource> {
        val from = if (integrated) lines.indexOfLast { it.contains(INTEGRATED) }.coerceAtLeast(0) else 0
        val counts = LinkedHashMap<String, Tally>()
        for (index in from until lines.size) {
            val line = lines[index]
            val head = HEAD.find(line) ?: continue
            val level = when (head.groupValues[3].uppercase()) {
                "WARN", "WARNING" -> 0
                "ERROR", "FATAL", "SEVERE" -> 1
                else -> {
                    if (!integrated && DONE.containsMatchIn(head.groupValues[6])) break
                    continue
                }
            }
            var message = head.groupValues[6]
            var source = (head.groupValues[4].ifEmpty { head.groupValues[5] }).substringBefore('/').trim()
            SOURCE.find(message)?.let {
                source = it.groupValues[1]
                message = it.groupValues[2]
            }
            if (source.isEmpty()) source = "Minecraft"
            val tally = counts.getOrPut(source) { Tally() }
            val at = head.groupValues[1]
            val text = clean(message).take(MAX_MESSAGE)
            if (level == 1) {
                tally.errors++
                if (tally.firstErrors.size < FIRST) tally.firstErrors += StartupLine(at, text)
            } else {
                tally.warnings++
                if (tally.firstWarnings.size < FIRST) tally.firstWarnings += StartupLine(at, text)
            }
        }
        return counts.map { (name, tally) -> StartupSource(name, tally.errors, tally.warnings, tally.firstErrors, tally.firstWarnings) }
            .sortedWith(compareByDescending<StartupSource> { it.errors }.thenByDescending { it.warnings }.thenBy { it.source.lowercase() })
    }

    private class Tally {
        var errors = 0
        var warnings = 0
        val firstErrors = ArrayList<StartupLine>()
        val firstWarnings = ArrayList<StartupLine>()
    }

    /** Stops after [limit] bytes. */
    private class BoundedStream(private val input: InputStream, private var limit: Long) : InputStream() {
        override fun read(): Int {
            if (limit <= 0) return -1
            return input.read().also { if (it >= 0) limit-- }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (limit <= 0) return -1
            val count = input.read(buffer, offset, minOf(length.toLong(), limit).toInt())
            if (count > 0) limit -= count
            return count
        }
    }
}
