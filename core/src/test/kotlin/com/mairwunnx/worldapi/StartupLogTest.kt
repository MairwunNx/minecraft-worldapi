package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.core.Boot
import com.mairwunnx.worldapi.core.ConsoleLog
import com.mairwunnx.worldapi.core.StartupLog
import com.mairwunnx.worldapi.core.Startups
import com.mairwunnx.worldapi.model.StartupReport
import com.mairwunnx.worldapi.model.StartupSource
import com.mairwunnx.worldapi.model.StartupLine
import com.mairwunnx.worldapi.model.Phase
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StartupLogTest {
    private val console = ConsoleLog({ 100 }, { listOf("secret-token-from-config") })

    @Test
    fun `Paper lines count by plugin, up to the done line`() {
        val sources = StartupLog.parse(listOf(
            "[20:47:27] [ServerMain/INFO]: [bootstrap] Loading Paper 26.3",
            "[20:47:29] [Worker-Main-4/ERROR]: No key layers in MapLike[{}]",
            "[20:47:30] [Server thread/WARN]: **** SERVER IS RUNNING IN OFFLINE/INSECURE MODE!",
            "[20:47:33] [Plan Non critical-pool-1/WARN]: [Plan] Downloading GeoLite2 requires accepting GeoLite2 EULA",
            "[20:47:33] [Plan Non critical-pool-1/ERROR]: [Plan] Failed to enable geolocation.",
            "java.lang.IllegalStateException: boom",
            "\tat some.Class.method(Class.java:1)",
            "[20:47:33] [Server thread/INFO]: <Steve> my chat",
            "[20:47:34] [Server thread/INFO]: Done (7.007s)! For help, type \"help\"",
            "[20:48:00] [Server thread/ERROR]: [Plan] Later, not during startup",
        ), integrated = false, console::clean)
        assertEquals(listOf("Minecraft", "Plan"), sources.map { it.source }.sorted())
        val plan = sources.first { it.source == "Plan" }
        assertEquals(1, plan.errors)
        assertEquals(1, plan.warnings)
        assertEquals("Failed to enable geolocation.", plan.firstErrors!!.single().message)
        assertEquals("20:47:33", plan.firstErrors.single().at)
        val minecraft = sources.first { it.source == "Minecraft" }
        assertEquals(1, minecraft.errors)
        assertEquals(1, minecraft.warnings)
        assertTrue(sources.none { source -> source.firstWarnings.orEmpty().any { "chat" in it.message } })
    }

    @Test
    fun `Fabric and NeoForge lines take the logger as the source`() {
        val fabric = StartupLog.parse(listOf(
            "[20:47:28] [ForkJoinPool-1-worker-2/WARN]: Mod worldapi uses the version dev",
            "[20:47:33] [Server thread/INFO]: Done (1.119s)! For help, type \"help\"",
        ), integrated = false, console::clean)
        assertEquals("Minecraft", fabric.single().source)
        val neoforge = StartupLog.parse(listOf(
            "[14dic2026 20:47:25.412] [main/WARN] [oshi.software.os.mac.MacOperatingSystem/]: Unable to parse version 27.2 to a codename.",
            "[14dic2026 20:47:28.082] [Server thread/ERROR] [net.minecraft.server.dedicated.DedicatedServer/]: Broken",
            "[14dic2026 20:47:29.207] [Server thread/INFO] [net.minecraft.server.dedicated.DedicatedServer/]: Done (1.117s)! For help, type \"help\"",
        ), integrated = false, console::clean)
        assertEquals(listOf("net.minecraft.server.dedicated.DedicatedServer", "oshi.software.os.mac.MacOperatingSystem"), neoforge.map { it.source })
        assertEquals("14dic2026 20:47:28.082", neoforge.first().firstErrors!!.single().at)
        assertEquals("Unable to parse version 27.2 to a codename.", neoforge.last().firstWarnings!!.single().message)
    }

    @Test
    fun `tokens are blanked and only the first five lines are kept`() {
        val lines = (1..8).map { "[10:00:0$it] [Server thread/WARN]: [Leaky] token secret-token-from-config and ${"ab".repeat(20)}" }
        val leaky = StartupLog.parse(lines, integrated = false, console::clean).single()
        assertEquals(8, leaky.warnings)
        assertEquals(StartupLog.FIRST, leaky.firstWarnings!!.size)
        assertEquals("token [token] and [redacted]", leaky.firstWarnings.first().message)
    }

    @Test
    fun `singleplayer starts at the last integrated server`() {
        val sources = StartupLog.parse(listOf(
            "[10:00:00] [Server thread/ERROR]: [Old] From the first world",
            "[10:00:00] [Server thread/INFO]: Done (1.0s)! For help, type \"help\"",
            "[10:05:00] [Server thread/INFO]: Starting integrated minecraft server version 26.3",
            "[10:05:01] [Server thread/WARN]: [New] From this world",
        ), integrated = true, console::clean)
        assertEquals(listOf("New"), sources.map { it.source })
    }

    @Test
    fun `the file is read up to the mark the server left when it was ready`() {
        val file = Files.createTempFile("latest", ".log")
        val first = "[10:00:00] [main/WARN]: [Early] before ready\n"
        Files.writeString(file, first + "[10:00:05] [main/WARN]: [Late] after ready\n")
        val report = StartupLog.read(file, first.length.toLong(), integrated = false, console::clean)
        assertTrue(report.read)
        assertEquals(listOf("Early"), report.sources.map { it.source })
        assertFalse(StartupLog.read(file.resolveSibling("missing.log"), null, false, console::clean).read)
        Files.delete(file)
    }

    @Test
    fun `the last run's report comes back as previous, once and without its own`() {
        val folder = Files.createTempDirectory("startups")
        val file = folder.resolve(Startups.FILE)
        assertNull(Startups(file).previous)
        val first = StartupReport("boot-1", Phase.RUNNING, "2026-12-14T19:00:00Z", "2026-12-14T19:00:05Z", 5.0, listOf("Broken"), 1, 0,
            listOf(StartupSource("Plan", 1, 0, listOf(StartupLine("19:00:03", "Failed")), emptyList())), true, previous = null)
        Startups(file).save(first.copy(previous = first))
        val second = Startups(file)
        assertEquals(first, second.previous)
        Files.writeString(file, "not json")
        assertNull(Startups(file).previous)
        folder.toFile().deleteRecursively()
    }

    @Test
    fun `a boot becomes ready and stops once`() {
        val boot = Boot()
        assertEquals(Phase.STARTING, boot.phase)
        assertNull(boot.readyAt)
        assertTrue(boot.ready { 42 })
        assertFalse(boot.ready { 7 })
        assertEquals(42, boot.logMark)
        assertEquals(Phase.RUNNING, boot.phase)
        assertTrue(boot.stopping())
        assertFalse(boot.stopping())
        assertEquals("stopping", boot.event("stopping").data["phase"].toString().trim('"'))
        assertTrue(Boot().id != boot.id)
    }
}
