package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.core.ConsoleLog
import com.mairwunnx.worldapi.core.Shell
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach

/** POST /server/shell's runner: output in order, the exit code, timeouts that kill the whole tree, cuts, and tokens blanked. */
class ShellTest {
    private val token = "secret-token-from-config"
    private val shell = Shell(ConsoleLog({ 10 }, { listOf(token) })::clean)
    private val folder = Files.createTempDirectory("shell")

    @BeforeEach
    fun unixOnly() = assumeFalse(System.getProperty("os.name").startsWith("Windows"), "These commands are for /bin/sh")

    @Test
    fun `runs in the folder and answers with the exit code and both streams in order`() {
        Files.writeString(folder.resolve("here.txt"), "")
        val result = shell.run("ls; echo out; echo err >&2; exit 3", folder, 10_000)!!
        assertEquals(3, result.exitCode)
        assertEquals("here.txt\nout\nerr\n", result.output)
        assertFalse(result.timedOut)
        assertFalse(result.truncated)
    }

    @Test
    fun `stdin is closed`() {
        val result = shell.run("cat; read line; echo read \$?", folder, 10_000)!!
        assertEquals(0, result.exitCode)
        assertEquals("read 1\n", result.output)
    }

    @Test
    fun `a timeout kills the command and what it started`() {
        val result = shell.run("sleep 60 & echo \$! > child; sh -c 'sleep 60' & echo \$! > other; echo started; wait", folder, 1_000)!!
        assertTrue(result.timedOut)
        assertNull(result.exitCode)
        assertEquals("started\n", result.output)
        assertTrue(result.durationMs < 10_000)
        for (name in listOf("child", "other")) {
            val pid = folder.resolve(name).readText().trim().toLong()
            val alive = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
            assertFalse(alive, "$name ($pid) still runs")
        }
    }

    @Test
    fun `a long output keeps its start and end`() {
        val result = shell.run("echo first; head -c 200000 /dev/zero | tr -c x x; echo; echo last", folder, 10_000)!!
        assertTrue(result.truncated)
        assertTrue(result.output.startsWith("first\nxxx"))
        assertTrue(result.output.endsWith("xxx\nlast\n"))
        assertContains(result.output, "bytes cut")
        assertTrue(result.output.length < 2 * Shell.HALF + 100)
    }

    @Test
    fun `an output of exactly the limit stays whole`() {
        val result = shell.run("head -c ${2 * Shell.HALF} /dev/zero | tr -c y y", folder, 10_000)!!
        assertFalse(result.truncated)
        assertEquals("y".repeat(2 * Shell.HALF), result.output)
    }

    @Test
    fun `tokens are blanked`() {
        val issued = "ab".repeat(32)
        val result = shell.run("echo $token; echo $issued", folder, 10_000)!!
        assertEquals("[token]\n[redacted]\n", result.output)
    }

    @Test
    fun `two commands run at once at most`() {
        val started = CountDownLatch(2)
        val threads = List(2) {
            Thread {
                started.countDown()
                shell.run("sleep 2", folder, 10_000)
            }.apply { start() }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        Thread.sleep(500)
        assertNull(shell.run("echo third", folder, 10_000))
        threads.forEach { it.join() }
        assertEquals("again\n", shell.run("echo again", folder, 10_000)!!.output)
    }
}
