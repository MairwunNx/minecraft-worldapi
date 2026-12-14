package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.admin.Panel
import com.mairwunnx.worldapi.api.Exposure
import com.mairwunnx.worldapi.config.ConfigFile
import com.mairwunnx.worldapi.routes.needsConsole
import com.mairwunnx.worldapi.routes.underLogs
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The small decisions behind /files, the loopback check, and the panel's same-origin rule. */
class GuardTest {
    @Test
    fun `logs need logs permission in any letter case`() {
        assertTrue(underLogs("logs"))
        assertTrue(underLogs("logs/latest.log"))
        assertTrue(underLogs("LOGS/latest.log"))
        assertTrue(underLogs("Logs/2026-12-01-1.log.gz"))
        assertFalse(underLogs("logsbackup/latest.log"))
        assertFalse(underLogs("plugins/logs/x.log"))
        assertFalse(underLogs(""))
    }

    @Test
    fun `operator and permission files need the console`() {
        assertTrue(needsConsole("ops.json"))
        assertTrue(needsConsole("OPS.JSON"))
        assertTrue(needsConsole("permissions.yml"))
        assertTrue(needsConsole("Permissions.YML"))
        assertFalse(needsConsole("whitelist.json"))
        assertFalse(needsConsole("plugins/x/permissions.yml"))
    }

    @Test
    fun `a loopback server refuses the null origin`() {
        assertTrue(Exposure.loopbackRequest("127.0.0.1:8110", null, emptyList()))
        assertTrue(Exposure.loopbackRequest("localhost:8110", "http://localhost:5173", emptyList()))
        assertFalse(Exposure.loopbackRequest("127.0.0.1:8110", "null", emptyList()))
        assertFalse(Exposure.loopbackRequest("127.0.0.1:8110", "https://evil.example", emptyList()))
        assertFalse(Exposure.loopbackRequest("evil.example", null, emptyList()))
        assertTrue(Exposure.loopbackRequest("127.0.0.1:8110", "https://site.example", listOf("https://site.example/")))
    }

    @Test
    fun `the panel's origin matches its host and port`() {
        assertTrue(Panel.sameOrigin(null, "localhost:8110"))
        assertTrue(Panel.sameOrigin("http://localhost:8110", "localhost:8110"))
        assertTrue(Panel.sameOrigin("http://LOCALHOST:8110", "localhost:8110"))
        // Behind a proxy that passes the public name without a port.
        assertTrue(Panel.sameOrigin("https://minecraft.mairwunnx.com", "minecraft.mairwunnx.com"))
        assertTrue(Panel.sameOrigin("https://minecraft.mairwunnx.com", "minecraft.mairwunnx.com:443"))
        assertTrue(Panel.sameOrigin("http://example.com", "example.com:80"))
        assertTrue(Panel.sameOrigin("http://[::1]:8110", "[::1]:8110"))
        // Another port on the same name is another site.
        assertFalse(Panel.sameOrigin("http://localhost:9999", "localhost:8110"))
        assertFalse(Panel.sameOrigin("https://example.com:8443", "example.com"))
        assertFalse(Panel.sameOrigin("http://example.com", "example.com:443"))
        assertFalse(Panel.sameOrigin("https://evil.example", "localhost:8110"))
        assertFalse(Panel.sameOrigin("null", "localhost:8110"))
        assertFalse(Panel.sameOrigin("http://localhost:8110", null))
        assertFalse(Panel.sameOrigin("http://localhost:8110", "localhost:nope"))
    }

    @Test
    fun `a new config file is readable by its owner only`() {
        val dir = Files.createTempDirectory("worldapi")
        val file = dir.resolve("config.yml")
        ConfigFile.load(file)
        assertEquals(listOf("config.yml"), Files.list(dir).use { files -> files.map { it.fileName.toString() }.toList() })
        if (Files.getFileAttributeView(file, PosixFileAttributeView::class.java) != null) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
        }
    }
}
