package com.mairwunnx.worldapi

import com.mairwunnx.worldapi.files.Apply
import com.mairwunnx.worldapi.model.ApplyHow
import com.mairwunnx.worldapi.model.CommandInfo
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FileWritten.apply: what a write needs before the server uses it. */
class ApplyTest {
    private val lists = setOf("ops.json", "whitelist.json", "banned-players.json", "banned-ips.json")
    private val root = Files.createTempDirectory("server").also {
        it.resolve("world").createDirectories().resolve("level.dat").writeText("")
    }
    private val plugins = mapOf("Mobs" to listOf("plugins/Mobs"), "Quiet" to listOf("plugins/Quiet"), "Own" to listOf("plugins/Own"))
    private val commands = listOf(
        CommandInfo("mobs", listOf("mb"), "Mobs", usage = "/mobs (give <player>|reload|top)"),
        CommandInfo("quiet", source = "Quiet", usage = "/quiet <reloading>"),
        CommandInfo("ownreload", source = "Own"),
        CommandInfo("reload", source = "minecraft", usage = "/reload"),
    )

    private fun paper(path: String) = Apply.shared(path, root, lists) ?: Apply.paper(path, plugins, commands)
    private fun mods(path: String, watched: Boolean = false) = Apply.shared(path, root, lists) ?: Apply.mods(path, watched)

    @Test
    fun `lists need nothing and data packs need minecraft reload on every platform`() {
        assertEquals(ApplyHow.NONE, paper("ops.json")!!.how)
        assertEquals(ApplyHow.NONE, mods("banned-players.json")!!.how)
        for (found in listOf(paper("world/datapacks/pack/data/x/function/a.mcfunction"), mods("world/datapacks/pack.zip"))) {
            assertEquals(ApplyHow.COMMAND, found!!.how)
            assertEquals("minecraft:reload", found.command)
        }
        // A datapacks folder outside a world is nobody's.
        assertNull(paper("backups/datapacks/a.json"))
    }

    @Test
    fun `Paper's configs and plugin jars need a restart`() {
        for (path in listOf("server.properties", "bukkit.yml", "spigot.yml", "commands.yml", "config/paper-global.yml", "config/paper-world-defaults.yml", "world/paper-world.yml", "plugins/Mobs.jar")) {
            assertEquals(ApplyHow.RESTART, paper(path)?.how, path)
        }
        assertNull(paper("notes.txt"))
    }

    @Test
    fun `a plugin's file needs its reload command when the server knows one, else a restart`() {
        assertEquals("mobs reload", paper("plugins/Mobs/config.yml")!!.command)
        assertEquals("ownreload", paper("plugins/Own/lang/en.yml")!!.command)
        // An argument named reloading isn't a reload subcommand.
        assertEquals(ApplyHow.RESTART, paper("plugins/Quiet/config.yml")!!.how)
        assertEquals(ApplyHow.RESTART, paper("plugins/Gone/config.yml")?.how ?: ApplyHow.RESTART)
        assertNull(Apply.reloadCommand(commands, "minecraft"))
        // A plain Bukkit command names its subcommands only when asked to complete them.
        val plan = listOf(CommandInfo("plan", source = "Plan"))
        assertNull(Apply.reloadCommand(plan, "Plan"))
        assertEquals("plan reload", Apply.reloadCommand(plan, "Plan", mapOf("plan" to listOf("info", "reload"))))
    }

    @Test
    fun `on the mods a config the loader watches needs nothing, the rest a restart`() {
        assertEquals(ApplyHow.NONE, mods("config/neoforge-synced.toml", watched = true)!!.how)
        assertEquals(ApplyHow.RESTART, mods("config/neoforge-synced.toml")!!.how)
        assertEquals(ApplyHow.RESTART, mods("config/sodium/options.json")!!.how)
        assertEquals(ApplyHow.RESTART, mods("server.properties")!!.how)
        assertEquals(ApplyHow.RESTART, mods("mods/lithium.jar")!!.how)
        assertNull(mods("mods/notes/readme.txt"))
        // A mod's config needs its reload command when Brigadier's usage shows one.
        val chunky = mapOf("chunky" to listOf("config/chunky"), "quiet" to listOf("config/quiet.json"))
        val tree = listOf(CommandInfo("chunky", source = "chunky", usage = "/chunky (cancel|reload|start)"), CommandInfo("quiet", source = "quiet", usage = "/quiet"))
        assertEquals("chunky reload", Apply.mods("config/chunky/config.json", false, chunky, tree)!!.command)
        assertEquals(ApplyHow.RESTART, Apply.mods("config/quiet.json", false, chunky, tree)!!.how)
        assertEquals(ApplyHow.NONE, Apply.mods("config/chunky/config.json", true, chunky, tree)!!.how)
    }
}
