package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.files.Syntax
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SyntaxTest {
    private fun problem(name: String, text: String) = assertNotNull(Syntax.check(name, text), "$name should fail:\n$text")

    @Test
    fun `a tab in YAML indentation points at its line`() {
        val found = problem("config.yml", "settings:\n  a: 1\n\tb: 2\n")
        assertEquals("yaml", found.format)
        assertEquals(3, found.line)
        assertEquals(1, found.column)
        assertContains(found.message, "tab", ignoreCase = true)
        assertEquals(2 to 1, problem("a.yml", "a:\n\tb: 1\n").let { it.line to it.column })
    }

    @Test
    fun `an unclosed quote and a broken indent fail`() {
        assertContains(problem("a.yaml", "a: \"open\nb: 2\n").message, "quoted scalar")
        assertEquals(3, problem("a.yml", "a:\n  b: 1\n c: 2\n").line)
    }

    @Test
    fun `a repeated key fails at its second place, nested ones too`() {
        val found = problem("a.yml", "a: 1\nb: 2\na: 3\n")
        assertEquals(3 to 1, found.line to found.column)
        assertContains(found.message, "first given at line 1")
        assertEquals(4, problem("a.yml", "top:\n  x: 1\n  y: 2\n  x: 3\n").line)
        // The same key in different sections is fine.
        assertNull(Syntax.check("a.yml", "one:\n  x: 1\ntwo:\n  x: 2\n"))
    }

    @Test
    fun `valid YAML of every kind passes`() {
        for (text in listOf(
            "", "# only a comment\n", "a: 1\n---\nb: 2\n",
            "base: &b\n  x: 1\nother:\n  <<: *b\n  y: 2\n",
            "loc:\n  ==: org.bukkit.Location\n  x: 1.0\nitem: !custom value\n",
            "? [a, b]\n: 1\nlist:\n- a\n- b: 1\n  c: 2\n",
        )) assertNull(Syntax.check("ok.yml", text), text)
    }

    @Test
    fun `JSON with a trailing comma fails at the comma's line`() {
        val found = problem("ops.json", "[\n  {\n    \"name\": \"a\",\n  }\n]\n")
        assertEquals("json", found.format)
        assertContains(found.message, "Trailing comma")
        assertEquals(3, found.line)
        assertNull(Syntax.check("ops.json", "[{\"name\": \"a\"}]"))
        assertNull(Syntax.check("pack.mcmeta", "{\"pack\": {\"pack_format\": 1}}"))
    }

    @Test
    fun `TOML with a table given twice fails`() {
        val found = problem("neoforge-server.toml", "[general]\nx = 1\n\n[general]\ny = 2\n")
        assertEquals("toml", found.format)
        assertEquals(4 to 1, found.line to found.column)
        assertContains(found.message, "previously defined")
        assertNull(Syntax.check("ok.toml", "[a]\nx = 1\n[a.b]\ny = \"z\"\narr = [1, 2]\n"))
    }

    @Test
    fun `HOCON names the line, and includes read nothing`() {
        val found = problem("main.conf", "a {\n  b = 1\n")
        assertEquals("hocon", found.format)
        assertEquals(3, found.line)
        assertNull(found.column)
        assertNull(Syntax.check("main.conf", "include \"other.conf\"\na { b = \${?HOME} }\nc = [1, 2]\n"))
    }

    @Test
    fun `properties check only their u escapes`() {
        val found = problem("server.properties", "motd=Hi\nlevel-name=\\u00zz\n")
        assertEquals(2 to 12, found.line to found.column)
        for (text in listOf("motd=\\u00a7aHi\n", "# \\uzz in a comment\n", "path=C:\\\\users\n", "a=b\\\n  \\u0041\n", "anything goes = here")) {
            assertNull(Syntax.check("server.properties", text), text)
        }
    }

    @Test
    fun `other files are not checked`() {
        assertNull(Syntax.format("notes.txt"))
        assertNull(Syntax.check("x.json5", "{a: 1,}"))
        assertNull(Syntax.check("start.sh", "{{{"))
    }

    @Test
    fun `context shows three lines on each side, numbered`() {
        val text = (1..10).joinToString("\n", postfix = "\n") { "line $it" }
        assertEquals((2..8).map { it to "line $it" }, Syntax.context(text, 5))
        assertEquals((1..4).map { it to "line $it" }, Syntax.context(text, 1))
        assertEquals((7..10).map { it to "line $it" }, Syntax.context(text, 10))
    }
}
