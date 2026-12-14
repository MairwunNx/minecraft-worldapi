package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.files.Glob
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GlobTest {
    @Test
    fun `a pattern without a slash matches a name at any depth`() {
        val name = Glob("*.db")
        assertTrue(name.matches("a.db"))
        assertTrue(name.matches("plugins/x/a.DB"))
        assertFalse(name.matches("plugins/x/a.dbx"))
    }

    @Test
    fun `a pattern with a slash matches from the root, and a folder covers what it holds`() {
        val anchored = Glob("plugins/*/secrets")
        assertTrue(anchored.matches("plugins/X/secrets/key.yml"))
        assertFalse(anchored.matches("plugins/X/Y/secrets"))
        val deep = Glob("**/cache")
        assertTrue(deep.matches("cache"))
        assertTrue(deep.matches("plugins/X/cache/a.bin"))
        assertTrue(Glob("**/config.yml").matches("plugins/TAB/config.yml"))
        assertTrue(Glob("plugins/LuckPerms/**").matches("plugins/luckperms"))
    }

    @Test
    fun `question marks, classes, and choices`() {
        assertTrue(Glob("?.txt").matches("a.txt"))
        assertFalse(Glob("?.txt").matches("ab.txt"))
        val choice = Glob("*.{yml,yaml}")
        assertTrue(choice.matches("a.yml"))
        assertTrue(choice.matches("b/a.YAML"))
        assertFalse(choice.matches("a.json"))
        assertTrue(Glob("r.[0-9].*.mca").matches("world/region/r.3.-1.mca"))
        assertFalse(Glob("r.[0-9].*.mca").matches("r.x.1.mca"))
        assertTrue(Glob("[abc].yml").matches("B.yml"))
        assertFalse(Glob("[!abc].yml").matches("a.yml"))
        assertTrue(Glob("[!abc].yml").matches("d.yml"))
        assertTrue(Glob("{plugins/TAB,config}/*.yml").matches("plugins/TAB/config.yml"))
        assertTrue(Glob("{plugins/TAB,config}/*.yml").matches("config/paper-global.yml"))
    }

    @Test
    fun `classes never cross a folder, and what isn't a glob stays literal`() {
        assertFalse(Glob("a[/]b").matches("a/b"))
        assertFalse(Glob("a[!x]b").matches("a/b"))
        assertTrue(Glob("a+b(c).yml").matches("a+b(c).yml"))
        assertTrue(Glob("[x.yml").matches("[x.yml"))
        assertTrue(Glob("a,b}.yml").matches("a,b}.yml"))
        assertTrue(Glob("[]a].yml").matches("].yml"))
        assertTrue(Glob("[\\^$].yml").matches("$.yml"))
        assertFailsWith<IllegalArgumentException> { Glob(" / ") }
    }
}
