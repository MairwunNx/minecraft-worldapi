package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.config.Scripts
import com.mairwunnx.worldapi.script.CompileError
import com.mairwunnx.worldapi.script.ScriptCompiler
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The default blocked list covers the network, private lookups, class definition, and file paths given as strings. */
class ScriptBlockTest {
    private val compiler = ScriptCompiler { Scripts().blockedApis }

    private fun compile(body: String) = compiler.compile(ScriptCompiler.wrapSnippet(body), Files.createTempDirectory("script"))

    @Test
    fun `escapes through the defaults are blocked`() {
        listOf(
            "return java.net.URI.create(\"http://example.com\").toURL().openStream().read();",
            "return java.lang.invoke.MethodHandles.privateLookupIn(String.class, java.lang.invoke.MethodHandles.lookup());",
            "return java.lang.invoke.MethodHandles.lookup().defineClass(new byte[0]);",
            "return java.lang.invoke.MethodHandles.lookup().defineHiddenClass(new byte[0], true);",
            "return java.lang.invoke.MethodHandles.lookup().ensureInitialized(String.class);",
            "new java.io.PrintWriter(\"out.txt\").close(); return null;",
            "new java.io.PrintStream(\"out.txt\").close(); return null;",
            "new java.util.Formatter(\"out.txt\").close(); return null;",
            "return new java.util.zip.ZipFile(\"world.zip\").size();",
        ).forEach { body ->
            val error = assertFailsWith<CompileError>(body) { compile(body) }
            assertTrue(error.diagnostics.any { it.startsWith("blocked:") }, "$body: ${error.diagnostics}")
        }
    }

    @Test
    fun `lambdas and string concatenation still compile`() {
        // Both reference MethodHandles.Lookup in the constant pool, so only its dangerous methods are blocked, not the class.
        compile("java.util.function.Supplier<String> s = () -> \"a\" + server.getOnlinePlayers().size(); return s.get();")
    }
}
