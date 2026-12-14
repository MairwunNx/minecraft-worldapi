package com.mairwunnx.worldapi.files

import com.mairwunnx.worldapi.routes.numbered

/**
 * Why an edit's oldText isn't in a file, and where the text most like it is. Agents miss most often on spaces:
 * the indentation, tabs, spaces at a line's end, quotes, line breaks. So the search first ignores spaces and
 * kinds of quotes, then names what differs line by line, and only then looks for lines alike in their text.
 */
internal object EditHints {
    /** The lines, before the context around them, a fragment shows at most. */
    private const val WINDOW = 16
    private const val CONTEXT = 2
    /** Files longer than this skip the search for similar lines; the search that ignores spaces still runs. */
    private const val MAX_LINES = 20_000
    /** Comparing letter by letter costs more: files longer than this look only for lines equal but for spaces. */
    private const val SIMILAR_LINES = 5_000
    /** Lines compared by similarity are cut to this many characters. */
    private const val SIMILAR_CHARS = 200
    private const val QUOTES = "'\"‘’‚‛“”„‟«»"

    class Hint(
        /** `line_endings`, `indentation`, `tabs`, `trailing_spaces`, `quotes`, `spaces`, `line_breaks`, `text`, or `nothing_similar`. */
        val reasons: List<String>,
        /** What differs, in words, to follow "the file". */
        val explanation: String,
        /** From 1: the first line of the closest text, and the last. */
        val first: Int? = null,
        val last: Int? = null,
        /** The closest text with lines around it, numbered as /files/read shows them. */
        val closest: String? = null,
    )

    /** [text] holds \n line breaks only; [old] isn't in it. */
    fun explain(text: String, old: String): Hint {
        val lines = text.split('\n')
        val (squeezed, positions) = squeeze(text)
        val wanted = squeeze(old).first
        if (wanted.isEmpty()) return Hint(listOf("nothing_similar"), "has nothing like it: oldText holds only spaces and line breaks")
        val at = squeezed.indexOf(wanted)
        if (at >= 0) return classify(text, lines, positions[at], positions[at + wanted.length - 1] + 1, old)
        return similar(lines, old)
    }

    /** The text without spaces and with every kind of quote as `"`, and where each character came from. */
    private fun squeeze(text: String): Pair<String, IntArray> {
        val out = StringBuilder(text.length)
        val positions = IntArray(text.length)
        text.forEachIndexed { index, char ->
            if (char.isWhitespace()) return@forEachIndexed
            positions[out.length] = index
            out.append(if (char in QUOTES) '"' else char)
        }
        return out.toString() to positions
    }

    private fun quotesAlike(text: String) = text.map { if (it in QUOTES) '"' else it }.joinToString("")

    /** The file's text from [start] to [end] differs from [old] only in spaces and quotes: says how, line by line. */
    private fun classify(text: String, lines: List<String>, start: Int, end: Int, old: String): Hint {
        val reasons = linkedSetOf<String>()
        val words = linkedSetOf<String>()
        var sent = old
        if ('\r' in sent) {
            reasons += "line_endings"
            words += "has LF line breaks where oldText has CRLF (\\r\\n)"
            sent = sent.replace("\r\n", "\n").replace('\r', '\n')
        }
        val firstLine = lineAt(text, start)
        val lastLine = lineAt(text, end - 1)
        val own = sent.split('\n').dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        val found = lines.subList(firstLine, lastLine + 1)
        if (own.size != found.size) {
            reasons += "line_breaks"
            words += "breaks this text into ${plural(found.size, "line")} where oldText has ${own.size}"
        } else {
            val startColumn = start - lineStart(text, firstLine)
            val endColumn = end - lineStart(text, lastLine)
            // oldText may start or end inside a line: there the indentation or the line's end isn't compared.
            val partStart = lines[firstLine].substring(0, startColumn).isNotBlank()
            val partEnd = lines[lastLine].substring(endColumn).isNotBlank()
            val deltas = linkedSetOf<Int>()
            own.indices.forEach { index ->
                val number = firstLine + index + 1
                var mine = own[index]
                var theirs = found[index]
                val cutStart = index == 0 && partStart
                val cutEnd = index == own.lastIndex && partEnd
                if (cutEnd) { theirs = theirs.substring(0, endColumn); mine = mine.trimEnd() }
                if (cutStart) { theirs = theirs.substring(startColumn); mine = mine.trimStart() }
                if (!cutStart) {
                    val mineLead = mine.takeWhile(::blank)
                    val theirLead = theirs.takeWhile(::blank)
                    // The first line may start inside the indentation, and the last end before a line's spaces, as text found exactly would.
                    val fits = index == 0 && theirLead.endsWith(mineLead)
                    if (mineLead != theirLead && !fits) when {
                        '\t' in theirLead && '\t' !in mineLead -> { reasons += "tabs"; words += "indents with tabs where oldText has spaces" }
                        '\t' in mineLead && '\t' !in theirLead -> { reasons += "tabs"; words += "indents with spaces where oldText has tabs" }
                        else -> deltas += theirLead.length - mineLead.length
                    }
                }
                if (!cutEnd) {
                    val mineTail = mine.takeLastWhile(::blank)
                    val theirTail = theirs.takeLastWhile(::blank)
                    if (mineTail != theirTail && !(index == own.lastIndex && theirTail.startsWith(mineTail))) {
                        reasons += "trailing_spaces"
                        words += if (theirTail.length > mineTail.length) "has spaces at the end of line ${number} where oldText has none"
                        else "has no spaces at the end of line ${number} where oldText has them"
                    }
                }
                val mineCore = mine.trim()
                val theirCore = theirs.trim()
                if (mineCore != theirCore) {
                    if (mineCore.filterNot(Char::isWhitespace) != theirCore.filterNot(Char::isWhitespace)) {
                        reasons += "quotes"
                        words += "has other quotes on line ${number}"
                    }
                    if (quotesAlike(mineCore) != quotesAlike(theirCore)) {
                        reasons += "spaces"
                        words += "has other spaces inside line ${number}"
                    }
                }
            }
            if (deltas.isNotEmpty()) {
                reasons += "indentation"
                val delta = deltas.singleOrNull()
                words += when {
                    delta == null -> "indents these lines differently, line by line"
                    delta > 0 -> "indents these lines ${plural(delta, "space")} more"
                    else -> "indents these lines ${plural(-delta, "space")} less"
                }
            }
        }
        if (reasons.isEmpty()) { reasons += "spaces"; words += "has other spaces or line breaks" }
        return Hint(reasons.toList(), listing(words.toList()), firstLine + 1, lastLine + 1, fragment(lines, firstLine, lastLine))
    }

    /** No text matches even without spaces: the lines most like oldText's, or nothing. */
    private fun similar(lines: List<String>, old: String): Hint {
        val nothing = Hint(listOf("nothing_similar"), "has nothing like it")
        if (lines.size > MAX_LINES) return nothing
        val own = old.replace("\r", "").split('\n').dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        val keys = own.map { squeeze(it).first }
        val theirs = lines.map { squeeze(it).first }
        // Lines equal but for spaces vote for where oldText would start; "}" and the like are too common to count.
        val wanted = keys.withIndex().filter { it.value.length >= 3 }.groupBy({ it.value }, { it.index })
        val votes = HashMap<Int, Int>()
        theirs.forEachIndexed { line, key -> wanted[key]?.forEach { index -> votes.merge(line - index, 1, Int::plus) } }
        val start = votes.entries.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })?.key ?: run {
            // No line matches: the file's line most like oldText's longest one.
            if (lines.size > SIMILAR_LINES) return nothing
            val longest = keys.indices.maxByOrNull { keys[it].length }?.takeIf { keys[it].length >= 3 } ?: return nothing
            val key = keys[longest].take(SIMILAR_CHARS)
            var best = -1
            var bestScore = 0.6
            theirs.forEachIndexed { line, candidate ->
                val other = candidate.take(SIMILAR_CHARS)
                val longer = maxOf(key.length, other.length)
                if (longer == 0 || minOf(key.length, other.length) < longer * bestScore) return@forEachIndexed
                val score = 1.0 - distance(key, other).toDouble() / longer
                if (score > bestScore) { bestScore = score; best = line }
            }
            if (best < 0) return nothing
            best - longest
        }
        val first = start.coerceIn(0, lines.lastIndex)
        val last = (start + own.size - 1).coerceIn(first, lines.lastIndex)
        val differs = own.indices.firstOrNull { index -> lines.getOrNull(start + index)?.let { squeeze(it).first } != keys[index] }
        val words = if (differs == null) "has other text here" else {
            val line = start + differs
            val shown = lines.getOrNull(line)?.takeIf { line >= 0 }?.trim()?.let(::short)
            if (shown == null) "has no line where oldText has \"${short(own[differs].trim())}\""
            else "has \"${shown}\" on line ${line + 1} where oldText has \"${short(own[differs].trim())}\""
        }
        return Hint(listOf("text"), words, first + 1, last + 1, fragment(lines, first, last))
    }

    /** Lines [first] to [last], from 0, with two lines around them, numbered as /files/read shows them. */
    private fun fragment(lines: List<String>, first: Int, last: Int): String {
        val end = minOf(last, first + WINDOW - 1)
        val from = maxOf(0, first - CONTEXT)
        var to = minOf(lines.lastIndex, end + CONTEXT)
        // A file ending with a line break splits into an empty last line, which /files/read doesn't show.
        if (to == lines.lastIndex && to > end && lines[to].isEmpty()) to--
        return numbered((from..to).map { it + 1 to lines[it].let { line -> if (line.length > 300) line.take(300) + "…" else line } })
    }

    private fun lineAt(text: String, index: Int): Int {
        var line = 0
        for (i in 0 until index) if (text[i] == '\n') line++
        return line
    }

    private fun lineStart(text: String, line: Int): Int {
        if (line == 0) return 0
        var seen = 0
        text.forEachIndexed { index, char -> if (char == '\n' && ++seen == line) return index + 1 }
        return text.length
    }

    private fun listing(words: List<String>) = if (words.size < 2) words.joinToString() else words.dropLast(1).joinToString(", ") + ", and " + words.last()

    private fun blank(char: Char) = char == ' ' || char == '\t'

    private fun short(text: String) = if (text.length > 80) text.take(80) + "…" else text

    private fun plural(count: Int, word: String) = if (count == 1) "1 ${word}" else "${count} ${word}s"

    /** Levenshtein's distance, in two rows. */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            previous = current.also { current = previous }
        }
        return previous[b.length]
    }
}
