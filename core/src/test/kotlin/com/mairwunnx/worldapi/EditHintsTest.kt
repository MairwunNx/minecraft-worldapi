package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.api.ApiException
import com.mairwunnx.worldapi.files.ConfigValues
import com.mairwunnx.worldapi.files.ConfigValues.Edit
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditHintsTest {
    private fun miss(text: String, vararg edits: Pair<String, String>): ApiException =
        assertFailsWith<ApiException> { ConfigValues.edit(text, edits.map { Edit(it.first, it.second, false) }) }

    private fun reasons(text: String, old: String) = miss(text, old to "x").edit!!.reasons

    @Test
    fun `another indentation names how many spaces and shows the lines`() {
        val error = miss("root:\n  child:\n    a: 1\n    b: 2\n", "  a: 1\n  b: 2" to "  a: 3\n  b: 2")
        assertEquals("edit_not_found", error.code)
        val edit = assertNotNull(error.edit)
        assertEquals(listOf("indentation"), edit.reasons)
        assertEquals(3, edit.line)
        assertEquals(4, edit.endLine)
        assertContains(error.message, "2 spaces more")
        assertEquals("1\troot:\n2\t  child:\n3\t    a: 1\n4\t    b: 2\n", edit.closest)
        assertContains(error.message, "3\t    a: 1")
        assertContains(reasons("a:\n  b: 1\n", "    b: 1").joinToString(), "indentation")
    }

    @Test
    fun `tabs, spaces at line ends, and spaces inside a line`() {
        assertEquals(listOf("tabs"), reasons("x:\n\ta: 1\n", "x:\n    a: 1"))
        // oldText may start inside the indentation, as an exact match may: only the quotes differ here.
        assertEquals(listOf("quotes"), reasons("x:\n    b: \"two\"\n", "b: 'two'"))
        assertEquals(listOf("trailing_spaces"), reasons("a: 1\n", "a: 1  "))
        assertEquals(listOf("tabs"), reasons("x:\n    a: 1\n", "x:\n\ta: 1"))
        assertEquals(listOf("trailing_spaces"), reasons("a: 1   \nb: 2\n", "a: 1\nb: 2"))
        assertEquals(listOf("trailing_spaces"), reasons("a: 1\nb: 2\n", "a: 1  \nb: 2"))
        assertEquals(listOf("spaces"), reasons("a:  1\n", "a: 1"))
        assertContains(miss("a: 1   \nb: 2\n", "a: 1\nb: 2" to "a: 2\nb: 2").message, "spaces at the end of line 1")
    }

    @Test
    fun `quotes, line endings, and line breaks`() {
        assertEquals(listOf("quotes"), reasons("name: \"Steve\"\n", "name: 'Steve'"))
        assertEquals(listOf("quotes"), reasons("motd: 'Hi'\n", "motd: ‘Hi’"))
        assertEquals(listOf("line_endings"), reasons("a: 1\nb: 2\n", "a: 1\r\nb: 2"))
        assertEquals(listOf("line_breaks"), reasons("a: 1\n\nb: 2\n", "a: 1\nb: 2"))
    }

    @Test
    fun `other text points at the line most like it`() {
        val single = miss("motd=Hi\nview-distance=10\nsimulation-distance=8\n", "view-distance=12" to "view-distance=16")
        assertEquals(listOf("text"), single.edit!!.reasons)
        assertEquals(2, single.edit!!.line)
        assertContains(single.message, "has \"view-distance=10\" on line 2")
        val block = miss("a:\n  b: 1\n  c: 2\n  d: 3\n", "  b: 1\n  c: 5\n  d: 3" to "  b: 1\n  c: 6\n  d: 3")
        assertEquals(listOf("text"), block.edit!!.reasons)
        assertEquals(2 to 4, block.edit!!.line to block.edit!!.endLine)
        assertContains(block.message, "on line 3")
    }

    @Test
    fun `nothing similar says so without a fragment`() {
        val error = miss("a: 1\nb: 2\n", "something else entirely" to "x")
        val edit = assertNotNull(error.edit)
        assertEquals(listOf("nothing_similar"), edit.reasons)
        assertNull(edit.line)
        assertNull(edit.closest)
        assertContains(error.message, "nothing like it")
    }

    @Test
    fun `line numbers from files read are left out when the text is then unique`() {
        val text = "a: 1\nb: 2\nc: 3\n"
        val edited = ConfigValues.edit(text, listOf(Edit("2\tb: 2\n3\tc: 3", "2\tb: 5\n3\tc: 3", false)))
        assertEquals("a: 1\nb: 5\nc: 3\n", edited.text)
        assertEquals(1, edited.notes.size)
        assertContains(edited.notes.single(), "line numbers")
        // cat -n pads them, and a line break at the end may stand alone.
        assertEquals("a: 1\nb: 7\nc: 3\n", ConfigValues.edit(text, listOf(Edit("     2\tb: 2\n", "     2\tb: 7\n", false))).text)
        // A file that holds such text itself matches as it is.
        assertEquals("1\ty\n", ConfigValues.edit("1\tx\n", listOf(Edit("1\tx", "1\ty", false))).text)
        assertTrue(ConfigValues.edit("1\tx\n", listOf(Edit("1\tx", "1\ty", false))).notes.isEmpty())
    }

    @Test
    fun `numbered text that isn't unique or isn't there says so`() {
        val twice = miss("x\nb: 2\nx\nb: 2\n", "1\tx\n2\tb: 2" to "1\tx\n2\tb: 3")
        assertEquals("edit_not_unique", twice.code)
        assertEquals(listOf(1, 3), twice.edit!!.lines)
        val missing = miss("a: 1\nb: 2\n", "2\tb: 9" to "2\tb: 8")
        assertEquals(listOf("line_numbers", "text"), missing.edit!!.reasons)
        assertContains(missing.message, "even without the line numbers")
    }

    @Test
    fun `edit_not_unique lists the lines, the first 20`() {
        val error = miss("a: 1\nb: 1\nc: 1\n", ": 1" to ": 2")
        assertEquals("edit_not_unique", error.code)
        assertEquals(listOf(1, 2, 3), error.edit!!.lines)
        assertEquals(3, error.edit!!.count)
        assertContains(error.message, "starting on lines 1, 2, 3")
        val many = miss((1..25).joinToString("") { "k\n" }, "k" to "v")
        assertEquals((1..20).toList(), many.edit!!.lines)
        assertEquals(25, many.edit!!.count)
    }

    @Test
    fun `a later edit that misses says none was applied`() {
        val error = miss("a: 1\nb: 2\n", "a: 1" to "a: 3", "b:  2" to "b: 4")
        assertEquals(1, error.edit!!.index)
        assertEquals(listOf("spaces"), error.edit!!.reasons)
        assertContains(error.message, "None of the 2 edits was applied")
        val first = miss("a: 1\n", "zzz" to "y")
        assertTrue("None of" !in first.message)
    }

    @Test
    fun `a CRLF file reports lines as read shows them`() {
        val error = miss("a: 1\r\n  b: 2\r\n", "a: 1\n b: 2" to "a: 1\n b: 3")
        assertEquals(listOf("indentation"), error.edit!!.reasons)
        assertEquals(1 to 2, error.edit!!.line to error.edit!!.endLine)
        assertTrue('\r' !in error.edit!!.closest!!)
    }
}
