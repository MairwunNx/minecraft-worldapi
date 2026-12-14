package com.mairwunnx.worldapi.files

/**
 * Glob patterns over paths relative to the server folder, with forward slashes, in any letter case, since a
 * server's disk may not tell them apart. `*` matches within one segment, `**` across any number, `?` one character,
 * `[abc]` one of those (`[!abc]` or `[^abc]` none of them, `[a-z]` a range), and `{yml,yaml}` any of the choices.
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
            var braces = 0
            while (i < glob.length) {
                val c = glob[i]
                when {
                    // "**/" matches no folder too, so "**/x" finds "x" at the top.
                    glob.startsWith("**/", i) -> { append("(?:.*/)?"); i += 3; continue }
                    glob.startsWith("**", i) -> { append(".*"); i += 2; continue }
                    c == '*' -> append("[^/]*")
                    c == '?' -> append("[^/]")
                    c == '[' -> {
                        val end = classEnd(glob, i)
                        if (end < 0) append(Regex.escape("[")) else { append(characterClass(glob.substring(i + 1, end))); i = end }
                    }
                    c == '{' -> { braces++; append("(?:") }
                    c == '}' && braces > 0 -> { braces--; append(')') }
                    c == ',' && braces > 0 -> append('|')
                    else -> append(Regex.escape(c.toString()))
                }
                i++
            }
            // An unclosed brace still makes a valid pattern: its choices run to the end.
            repeat(braces) { append(')') }
        }

        /** Where the class opened at [start] closes; a `]` right after `[` or `[!` belongs to the class. -1 when it never does. */
        private fun classEnd(glob: String, start: Int): Int {
            var i = start + 1
            if (i < glob.length && (glob[i] == '!' || glob[i] == '^')) i++
            if (i < glob.length && glob[i] == ']') i++
            while (i < glob.length && glob[i] != ']') i++
            return if (i < glob.length) i else -1
        }

        /** A glob's `[...]` as a regex class that never matches a slash, ranges kept, everything else literal. */
        private fun characterClass(body: String): String {
            val negated = body.startsWith("!") || body.startsWith("^")
            val chars = (if (negated) body.drop(1) else body).filter { it != '/' }
            if (chars.isEmpty()) return if (negated) "[^/]" else "(?!)"
            return buildString {
                append(if (negated) "[^/" else "[")
                chars.forEachIndexed { index, c ->
                    val range = c == '-' && index > 0 && index < chars.length - 1
                    append(if (range) "-" else if (c.isLetterOrDigit()) c.toString() else "\\" + c)
                }
                append("]")
            }
        }

        /** Compiles each pattern once; a blank one is skipped. */
        fun all(patterns: List<String>): List<Glob> = patterns.filter { it.isNotBlank() }.map(::Glob)
    }
}
