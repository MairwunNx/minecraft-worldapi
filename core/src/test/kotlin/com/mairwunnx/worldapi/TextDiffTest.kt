package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.files.TextDiff
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextDiffTest {
    private fun diff(before: String, after: String, created: Boolean = false) = TextDiff.unified(before, after, "f.txt", created)

    private val letters = "a\nb\nc\nd\ne\nf\ng\nh\n"

    @Test
    fun `an inserted line shows with three lines around it`() {
        val result = diff(letters, letters.replace("d\n", "d\nX\n"))
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -2,6 +2,7 @@\n b\n c\n d\n+X\n e\n f\n g\n", result.text)
        assertEquals(1, result.added)
        assertEquals(0, result.removed)
        assertFalse(result.truncated)
    }

    @Test
    fun `a removed first line`() {
        val result = diff("a\nb\nc\n", "b\nc\n")
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -1,3 +1,2 @@\n-a\n b\n c\n", result.text)
        assertEquals(0 to 1, result.added to result.removed)
    }

    @Test
    fun `a changed line reads removed first, then added`() {
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -1,3 +1,3 @@\n a\n-b\n+B\n c\n", diff("a\nb\nc\n", "a\nB\nc\n").text)
    }

    @Test
    fun `a last line without a line break says so`() {
        assertEquals(
            "--- a/f.txt\n+++ b/f.txt\n@@ -1,2 +1,2 @@\n a\n-b\n\\ No newline at end of file\n+c\n\\ No newline at end of file\n",
            diff("a\nb", "a\nc").text,
        )
        // Adding the line break changes the last line.
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -1,1 +1,1 @@\n-a\n\\ No newline at end of file\n+a\n", diff("a", "a\n").text)
    }

    @Test
    fun `CRLF lines compare whole and print without the carriage return`() {
        val result = diff("a\r\nb\r\nc\r\n", "a\r\nB\r\nc\r\n")
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -1,3 +1,3 @@\n a\n-b\n+B\n c\n", result.text)
        // Turning CRLF into LF changes every line.
        val endings = diff("a\r\nb\r\n", "a\nb\n")
        assertEquals(2 to 2, endings.added to endings.removed)
    }

    @Test
    fun `a new file comes from dev null, and no change gives no diff`() {
        assertEquals("--- /dev/null\n+++ b/f.txt\n@@ -0,0 +1,2 @@\n+a\n+b\n", diff("", "a\nb\n", created = true).text)
        assertEquals("--- a/f.txt\n+++ b/f.txt\n@@ -1,2 +0,0 @@\n-a\n-b\n", diff("a\nb\n", "").text)
        val same = diff(letters, letters)
        assertEquals("", same.text)
        assertEquals(0 to 0, same.added to same.removed)
    }

    @Test
    fun `changes far apart get their own hunks, close ones share one`() {
        val before = (1..30).joinToString("") { "$it\n" }
        val far = diff(before, before.replace("\n3\n", "\nthree\n").replace("\n25\n", "\ntwenty-five\n")).text
        assertEquals(listOf("@@ -1,6 +1,6 @@", "@@ -22,7 +22,7 @@"), far.lines().filter { it.startsWith("@@") })
        val close = diff(before, before.replace("\n3\n", "\nthree\n").replace("\n9\n", "\nnine\n")).text
        assertEquals(listOf("@@ -1,12 +1,12 @@"), close.lines().filter { it.startsWith("@@") })
    }

    @Test
    fun `a long diff stops at 8 KiB and still counts every line`() {
        val before = (1..2_000).joinToString("") { "line $it\n" }
        val after = (1..2_000).joinToString("") { "changed $it\n" }
        val result = diff(before, after)
        assertTrue(result.truncated)
        assertTrue(result.text.toByteArray().size <= TextDiff.MAX_BYTES)
        assertEquals(2_000 to 2_000, result.added to result.removed)
        // A single line too long to fit is cut rather than left out.
        val long = diff("x\n", "y".repeat(20_000) + "\n")
        assertTrue(long.truncated)
        assertTrue(long.text.endsWith("…\n"))
        assertTrue(long.text.toByteArray().size <= TextDiff.MAX_BYTES)
    }

    @Test
    fun `past 10 000 lines only the common start and end match`() {
        val before = (1..12_000).joinToString("") { "$it\n" }
        val after = before.replace("\n100\n", "\nhundred\n").replace("\n11000\n", "\neleven thousand\n")
        val result = diff(before, after)
        assertEquals(10_901 to 10_901, result.added to result.removed)
        val small = (1..9_000).joinToString("") { "$it\n" }
        val exact = diff(small, small.replace("\n100\n", "\nhundred\n").replace("\n8000\n", "\neight thousand\n"))
        assertEquals(2 to 2, exact.added to exact.removed)
    }

    @Test
    fun `random edits give the shortest diff, and it applies`() {
        val random = Random(42)
        repeat(300) {
            val old = List(random.nextInt(0, 25)) { "${"abcde"[random.nextInt(5)]}\n" }
            val new = List(random.nextInt(0, 25)) { "${"abcde"[random.nextInt(5)]}\n" }
            val result = diff(old.joinToString(""), new.joinToString(""))
            val common = lcs(old, new)
            assertEquals(new.size - common to old.size - common, result.added to result.removed, "$old -> $new")
            assertEquals(new.map { it.removeSuffix("\n") }, apply(old.map { it.removeSuffix("\n") }, result.text), "$old -> $new")
        }
    }

    private fun lcs(a: List<String>, b: List<String>): Int {
        val table = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            table[i][j] = if (a[i] == b[j]) table[i + 1][j + 1] + 1 else maxOf(table[i + 1][j], table[i][j + 1])
        }
        return table[0][0]
    }

    /** Applies a unified diff to [old], checking every context and removed line on the way. */
    private fun apply(old: List<String>, diff: String): List<String> {
        if (diff.isEmpty()) return old
        val out = ArrayList<String>()
        var at = 0
        val header = Regex("""@@ -(\d+),(\d+) \+(\d+),(\d+) @@""")
        for (line in diff.lines().drop(2).dropLast(1)) {
            val hunk = header.matchEntire(line)
            if (hunk != null) {
                val (start, count) = hunk.destructured.let { (s, c) -> s.toInt() to c.toInt() }
                val until = if (count == 0) start else start - 1
                while (at < until) out += old[at++]
                continue
            }
            when (line[0]) {
                ' ' -> { assertEquals(old[at], line.substring(1)); out += old[at++] }
                '-' -> { assertEquals(old[at], line.substring(1)); at++ }
                '+' -> out += line.substring(1)
            }
        }
        while (at < old.size) out += old[at++]
        return out
    }
}
