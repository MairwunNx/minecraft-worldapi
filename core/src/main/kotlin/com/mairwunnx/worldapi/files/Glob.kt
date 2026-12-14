package com.mairwunnx.worldapi.files

/**
 * Glob patterns over paths relative to the server folder, with forward slashes, in any letter case, since a
 * server's disk may not tell them apart. `*` matches within one segment, `**` across any number, `?` one character.
 * A pattern without a slash matches a file or folder of that name at any depth, as in .gitignore (`*.db`, `secrets`);
 * one with a slash matches from the server folder (`plugins/LuckPerms`). A match on a folder covers everything in it.
 */
class Glob(val pattern: String) {
    private val anywhere: Boolean
    private val regex: Regex

    init {
        // A match on a folder covers what's inside, so "x/**" is "x", and hides the folder itself too.
        val clean = pattern.trim().replace('\\', '/').trim('/').removeSuffix("/**")
        require(clean.isNotEmpty()) { "A glob pattern can't be empty" }
        anywhere = '/' !in clean
        regex = Regex(translate(clean), RegexOption.IGNORE_CASE)
    }

    /** Whether [relative] or one of the folders it lies in matches. */
    fun matches(relative: String): Boolean {
        val parts = relative.replace('\\', '/').trim('/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return false
        return if (anywhere) parts.any(regex::matches)
        else (1..parts.size).any { regex.matches(parts.subList(0, it).joinToString("/")) }
    }

    override fun toString() = pattern

    companion object {
        private fun translate(glob: String): String = buildString {
            var i = 0
            while (i < glob.length) {
                val c = glob[i]
                when {
                    // "**/" matches no folder too, so "**/x" finds "x" at the top.
                    glob.startsWith("**/", i) -> { append("(?:.*/)?"); i += 3; continue }
                    glob.startsWith("**", i) -> { append(".*"); i += 2; continue }
                    c == '*' -> append("[^/]*")
                    c == '?' -> append("[^/]")
                    else -> append(Regex.escape(c.toString()))
                }
                i++
            }
        }

        /** Compiles each pattern once; a blank one is skipped. */
        fun all(patterns: List<String>): List<Glob> = patterns.filter { it.isNotBlank() }.map(::Glob)
    }
}
