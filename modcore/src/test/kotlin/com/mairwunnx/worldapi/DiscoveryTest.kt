package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.modcore.Discovery
import java.nio.file.Files
import java.util.logging.Logger
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The discovery folder holds tokens: an entry goes with its world, and one a killed game left goes at the next start. */
class DiscoveryTest {
    private val folder = Files.createTempDirectory("worldapi-discovery")

    @BeforeTest
    fun point() {
        System.setProperty("worldapi.discovery", folder.toString())
    }

    @AfterTest
    fun reset() {
        System.clearProperty("worldapi.discovery")
    }

    private fun entry(pid: Long) = """{"url":"http://127.0.0.1:1","token":"t","world":"w","platform":"fabric","version":"dev","pid":$pid,"startedAt":"2026-12-14T00:00:00Z"}"""

    @Test
    fun `publishing removes entries of games that are gone, and closing removes its own`() {
        // Above every system's largest process id, so no process has it.
        val dead = folder.resolve("25001.json").apply { writeText(entry(Int.MAX_VALUE.toLong())) }
        val alive = folder.resolve("25002.json").apply { writeText(entry(ProcessHandle.current().pid())) }
        val unreadable = folder.resolve("25003.json").apply { writeText("not json") }

        val close = Discovery.publish(Discovery.entry("http://127.0.0.1:25000", "token", "World", "fabric", "dev"), 25000, Logger.getAnonymousLogger())
        val own = folder.resolve("25000.json")
        assertTrue(own.exists())
        assertFalse(dead.exists())
        assertTrue(alive.exists())
        assertTrue(unreadable.exists())

        close()
        assertFalse(own.exists())
        assertTrue(alive.exists())
    }
}
