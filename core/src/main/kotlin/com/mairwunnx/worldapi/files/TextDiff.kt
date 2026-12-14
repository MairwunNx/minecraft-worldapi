package com.mairwunnx.worldapi.files

/**
 * What a write changed, as `diff -u` prints it: the common start and end of both texts match first,
 * then Myers' algorithm matches the lines between them. Lines keep their endings when they're compared,
 * so turning CRLF into LF shows as a change, and a last line without a line break says so.
 */
object TextDiff {
    /** Unchanged lines around each change. */
    const val CONTEXT = 3

    /** The longest diff an answer carries, in UTF-8 bytes. */
    const val MAX_BYTES = 8 * 1024

    /** Past this many lines in either text, only the common start and end match, and the rest shows as replaced. */
    const val MAX_LINES = 10_000

    /** Past this many changed lines, Myers gives up the same way, so a rewritten file doesn't cost seconds. */
    private const val MAX_EDITS = 1_000

    /** [text] is empty when nothing changed. [added] and [removed] count the whole diff, cut or not. */
    class Result(val text: String, val truncated: Boolean, val added: Int, val removed: Int)

    private class Line(val kind: Char, val text: String)

    /** The diff of [before] and [after] for [path], with `/dev/null` as the old name when the write [created] the file. */
    fun unified(before: String, after: String, path: String, created: Boolean = false): Result {
        val old = lines(before)
        val new = lines(after)
        val ops = ops(old, new)
        val added = ops.count { it.kind == '+' }
        val removed = ops.count { it.kind == '-' }
        if (added == 0 && removed == 0) return Result("", false, 0, 0)
        val out = Printer()
        out.line(if (created) "--- /dev/null" else "--- a/$path")
        out.line("+++ b/$path")
        // How many old and new lines the operations before each index took.
        val oldBefore = IntArray(ops.size + 1)
        val newBefore = IntArray(ops.size + 1)
        for ((index, op) in ops.withIndex()) {
            oldBefore[index + 1] = oldBefore[index] + if (op.kind != '+') 1 else 0
            newBefore[index + 1] = newBefore[index] + if (op.kind != '-') 1 else 0
        }
        var index = 0
        while (index < ops.size && !out.full) {
            if (ops[index].kind == ' ') { index++; continue }
            val start = maxOf(0, index - CONTEXT)
            var end = index + 1
            var next = index + 1
            while (next < ops.size) {
                if (ops[next].kind != ' ') { end = ++next; continue }
                var run = next
                while (run < ops.size && ops[run].kind == ' ') run++
                // Changes closer than twice the context share one hunk, as in diff -u.
                if (run < ops.size && run - next <= 2 * CONTEXT) next = run else break
            }
            val stop = minOf(ops.size, end + CONTEXT)
            val oldCount = oldBefore[stop] - oldBefore[start]
            val newCount = newBefore[stop] - newBefore[start]
            // An empty side names the line before it, as diff -u does: -0,0 for a file that was empty.
            val oldStart = if (oldCount == 0) oldBefore[start] else oldBefore[start] + 1
            val newStart = if (newCount == 0) newBefore[start] else newBefore[start] + 1
            out.line("@@ -$oldStart,$oldCount +$newStart,$newCount @@")
            for (op in ops.subList(start, stop)) {
                if (out.full) break
                out.line(op.kind + op.text.removeSuffix("\n").removeSuffix("\r"))
                if (!op.text.endsWith('\n')) out.line("\\ No newline at end of file")
            }
            index = stop
        }
        return Result(out.text.toString(), out.full, added, removed)
    }

    /** Lines with their endings; an empty text has none. */
    internal fun lines(text: String): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val end = text.indexOf('\n', start)
            if (end < 0) { lines += text.substring(start); break }
            lines += text.substring(start, end + 1)
            start = end + 1
        }
        return lines
    }

    private fun ops(old: List<String>, new: List<String>): List<Line> {
        var prefix = 0
        while (prefix < old.size && prefix < new.size && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < old.size - prefix && suffix < new.size - prefix && old[old.size - 1 - suffix] == new[new.size - 1 - suffix]) suffix++
        val oldMiddle = old.subList(prefix, old.size - suffix)
        val newMiddle = new.subList(prefix, new.size - suffix)
        val ops = ArrayList<Line>(old.size + new.size)
        for (line in old.subList(0, prefix)) ops += Line(' ', line)
        val middle = if (old.size > MAX_LINES || new.size > MAX_LINES) null else myers(oldMiddle, newMiddle)
        ops += middle ?: (oldMiddle.map { Line('-', it) } + newMiddle.map { Line('+', it) })
        for (line in old.subList(old.size - suffix, old.size)) ops += Line(' ', line)
        return ops
    }

    /** The shortest edit from [old] to [new], with removed lines before added ones in each change; null past [MAX_EDITS]. */
    private fun myers(old: List<String>, new: List<String>): List<Line>? {
        val ids = HashMap<String, Int>()
        val a = IntArray(old.size) { ids.getOrPut(old[it]) { ids.size } }
        val b = IntArray(new.size) { ids.getOrPut(new[it]) { ids.size } }
        val n = a.size
        val m = b.size
        val max = minOf(n + m, MAX_EDITS)
        val offset = max + 1
        val v = IntArray(2 * max + 3)
        // Before step d, the furthest x on diagonals -d-1..d+1, to walk the path back.
        val trace = ArrayList<IntArray>()
        for (d in 0..max) {
            trace += v.copyOfRange(offset - d - 1, offset + d + 2)
            for (k in -d..d step 2) {
                var x = if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) v[offset + k + 1] else v[offset + k - 1] + 1
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) { x++; y++ }
                v[offset + k] = x
                if (x >= n && y >= m) return path(trace, old, new)
            }
        }
        return null
    }

    private fun path(trace: List<IntArray>, old: List<String>, new: List<String>): List<Line> {
        val reversed = ArrayList<Line>()
        var x = old.size
        var y = new.size
        for (d in trace.indices.reversed()) {
            val before = trace[d]
            fun furthest(k: Int) = before[k + d + 1]
            val k = x - y
            val previous = if (k == -d || (k != d && furthest(k - 1) < furthest(k + 1))) k + 1 else k - 1
            val previousX = furthest(previous)
            val previousY = previousX - previous
            while (x > previousX && y > previousY) { reversed += Line(' ', old[x - 1]); x--; y-- }
            if (d > 0) {
                if (x == previousX) reversed += Line('+', new[y - 1]) else reversed += Line('-', old[x - 1])
            }
            x = previousX
            y = previousY
        }
        // Each run of changes reads removed lines first, then added ones.
        val ops = ArrayList<Line>(reversed.size)
        val removed = ArrayList<Line>()
        val added = ArrayList<Line>()
        for (line in reversed.asReversed()) {
            when (line.kind) {
                '-' -> removed += line
                '+' -> added += line
                else -> { ops += removed; ops += added; removed.clear(); added.clear(); ops += line }
            }
        }
        ops += removed
        ops += added
        return ops
    }

    /** Lines up to [MAX_BYTES]; a line that doesn't fit whole is cut, and nothing more goes in after it. */
    private class Printer {
        val text = StringBuilder()
        var bytes = 0
        var full = false

        fun line(line: String) {
            if (full) return
            val size = utf8(line) + 1
            if (bytes + size <= MAX_BYTES) {
                text.append(line).append('\n')
                bytes += size
                return
            }
            full = true
            var room = MAX_BYTES - bytes - 4
            if (room < 80) return
            val cut = StringBuilder()
            for (char in line) {
                room -= utf8(char.toString())
                if (room < 0) break
                cut.append(char)
            }
            text.append(cut).append("…\n")
        }

        private fun utf8(text: String): Int {
            var size = 0
            for (char in text) size += when {
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                char.isSurrogate() -> 2
                else -> 3
            }
            return size
        }
    }
}
