package com.mairwunnx.worldapi.core

import java.nio.charset.Charset
import java.nio.file.Path
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Runs shell commands in the server folder for POST /server/shell: `/bin/sh -c` on Unix, `cmd.exe /c` on Windows.
 * stdin is closed, so an interactive command reads EOF at once; the environment is the server's. stdout and stderr
 * come together in the order they arrive, the first and last [HALF] bytes of them kept. A command that runs out of
 * time dies with every process it started. [MAX_RUNNING] run at once at most. [clean] takes tokens out of the output.
 */
class Shell(private val clean: (String) -> String) {
    private val slots = Semaphore(MAX_RUNNING)

    class Result(val exitCode: Int?, val output: String, val durationMs: Long, val timedOut: Boolean, val truncated: Boolean)

    /** Blocks until the command ends or [timeoutMillis] pass; null when [MAX_RUNNING] commands run already. An interrupt kills it too. */
    fun run(command: String, folder: Path, timeoutMillis: Long): Result? {
        if (!slots.tryAcquire()) return null
        try {
            return execute(command, folder, timeoutMillis)
        } finally {
            slots.release()
        }
    }

    private fun execute(command: String, folder: Path, timeoutMillis: Long): Result {
        val started = System.nanoTime()
        val process = ProcessBuilder(arguments(command)).directory(folder.toFile()).redirectErrorStream(true).start()
        process.outputStream.close()
        val output = Output()
        val reader = Thread({
            runCatching {
                process.inputStream.use { input ->
                    val buffer = ByteArray(8_192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.add(buffer, read)
                    }
                }
            }
        }, "WorldAPI shell output").apply { isDaemon = true; start() }
        var timedOut = false
        try {
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                timedOut = true
                kill(process)
                process.waitFor(KILL_WAIT_MILLIS, TimeUnit.MILLISECONDS)
            }
            // A process left running in the background may keep the output open: read what came, and stop waiting.
            reader.join(READ_WAIT_MILLIS)
        } finally {
            if (process.isAlive) kill(process)
        }
        val (text, truncated) = output.text(charset)
        val exitCode = if (timedOut) null else process.exitValue()
        return Result(exitCode, clean(text), (System.nanoTime() - started) / 1_000_000, timedOut, truncated)
    }

    /** The first and last [HALF] bytes of what a command printed, and how many came in all. */
    private class Output {
        private val head = ByteArray(HALF)
        private val tail = ByteArray(HALF)
        private var total = 0L

        @Synchronized
        fun add(bytes: ByteArray, count: Int) {
            for (index in 0 until count) {
                val at = total
                if (at < HALF) head[at.toInt()] = bytes[index] else tail[((at - HALF) % HALF).toInt()] = bytes[index]
                total++
            }
        }

        @Synchronized
        fun text(charset: Charset): Pair<String, Boolean> {
            if (total <= HALF) return String(head, 0, total.toInt(), charset) to false
            val rest = total - HALF
            if (rest <= HALF) return String(head + tail.copyOf(rest.toInt()), charset) to false
            // The ring's oldest byte sits where the next one would go.
            val start = (rest % HALF).toInt()
            val last = tail.copyOfRange(start, HALF) + tail.copyOfRange(0, start)
            val cut = rest - HALF
            return (String(head, charset) + "\n… $cut bytes cut …\n" + String(last, charset)) to true
        }
    }

    companion object {
        /** Bytes kept from the start of the output, and as many from its end. */
        const val HALF = 32 * 1_024
        const val MAX_RUNNING = 2
        const val MAX_TIMEOUT_SECONDS = 600
        const val DEFAULT_TIMEOUT_SECONDS = 60
        private const val KILL_WAIT_MILLIS = 2_000L
        private const val READ_WAIT_MILLIS = 1_000L

        private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

        /** What runs the command, as the answer names it. */
        val name: String = if (windows) "cmd.exe" else "/bin/sh"

        // cmd.exe prints in the system's code page; everything else here speaks UTF-8.
        private val charset: Charset =
            if (windows) runCatching { Charset.forName(System.getProperty("native.encoding")) }.getOrDefault(Charsets.UTF_8) else Charsets.UTF_8

        /**
         * On Windows the command goes in quotes, which `/s` strips again, so cmd.exe reads it exactly as sent; Java passes
         * an argument already in quotes as it is. `/d` skips the AutoRun commands of the registry.
         */
        private fun arguments(command: String): List<String> =
            if (windows) listOf(System.getenv("ComSpec") ?: "cmd.exe", "/d", "/s", "/c", "\"$command\"") else listOf("/bin/sh", "-c", command)

        /**
         * Kills [process] and everything it started. The descendants are listed first: once their parent dies, they
         * belong to no one and the list would miss them. Each one's own children are listed before it dies too.
         */
        fun kill(process: Process) {
            val handle = process.toHandle()
            val queue = ArrayDeque(handle.descendants().toList())
            handle.destroyForcibly()
            val seen = HashSet<Long>()
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (!seen.add(next.pid())) continue
                queue += next.descendants().toList()
                next.destroyForcibly()
            }
        }
    }
}
