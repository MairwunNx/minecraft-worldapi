package com.mairwunnx.worldapi.routes

import com.mairwunnx.worldapi.api.PaperCall
import com.mairwunnx.worldapi.api.Scope
import com.mairwunnx.worldapi.api.badRequest
import com.mairwunnx.worldapi.api.notFound
import com.mairwunnx.worldapi.bukkit.findWorld
import com.mairwunnx.worldapi.bukkit.hides
import com.mairwunnx.worldapi.bukkit.view
import com.mairwunnx.worldapi.bukkit.world
import com.mairwunnx.worldapi.model.Border
import com.mairwunnx.worldapi.model.BorderPatch
import com.mairwunnx.worldapi.model.GameRuleView
import com.mairwunnx.worldapi.model.Position
import com.mairwunnx.worldapi.model.ServerSpawn
import com.mairwunnx.worldapi.model.ServerSpawnPatch
import com.mairwunnx.worldapi.model.Weather
import com.mairwunnx.worldapi.model.WorldPatch
import com.mairwunnx.worldapi.model.WorldSummary
import com.mairwunnx.worldapi.model.WorldTime
import com.mairwunnx.worldapi.model.WorldView
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import org.bukkit.Difficulty
import org.bukkit.GameRule
import org.bukkit.GameRules
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.World

val worldRoutes = endpoints("Worlds", Scope.SERVER_READ) {
    get("/worlds", "Every loaded world") {
        val admin = principal.has(Scope.SERVER_CONTROL)
        main { api.server.worlds.map { WorldSummary(it.name, it.key.asString(), it.environment.name.lowercase(), visiblePlayers(it), if (admin) it.seed.toString() else null) } }
    }

    get("/worlds/{world}", "Time, weather, moon, border, rules, and load of one world") {
        val admin = principal.has(Scope.SERVER_CONTROL)
        main { world().let { worldView(it, admin, visiblePlayers(it)) } }
    }

    patch<WorldPatch, WorldView>("/worlds/{world}", "Change time, weather, difficulty, spawn, or PvP", Scope.WORLD_WRITE) { patch ->
        val admin = principal.has(Scope.SERVER_CONTROL)
        main {
            val world = world()
            auditTarget = world.name
            patch.apply(world)
            worldView(world, admin, visiblePlayers(world))
        }
    }

    get("/spawn", "Where players join for the first time and respawn without a bed") {
        main { serverSpawn(api.server) }
    }

    patch<ServerSpawnPatch, ServerSpawn>(
        "/spawn", "Move the spawn point, change its world, or its respawn radius", Scope.WORLD_WRITE,
        description = "`x`, `y`, and `z` come together. `world` alone moves the respawn to that world's own spawn; with coordinates, to that spot in it.",
    ) { patch ->
        main {
            val server = api.server
            val world = patch.world?.let { server.findWorld(it) ?: notFound("world_not_found", "No world \"$it\"") } ?: server.respawnWorld
            checkSpawn(patch, world.minHeight, world.maxHeight)
            if (world != server.respawnWorld) server.respawnWorld = world
            val now = world.spawnLocation
            if (patch.x != null || patch.yaw != null || patch.pitch != null) {
                world.setSpawnLocation(Location(world, (patch.x ?: now.blockX).toDouble(), (patch.y ?: now.blockY).toDouble(), (patch.z ?: now.blockZ).toDouble(), patch.yaw ?: now.yaw, patch.pitch ?: now.pitch))
            }
            patch.respawnRadius?.let { world.setGameRule(GameRules.RESPAWN_RADIUS, it) }
            serverSpawn(server).also { auditTarget = "${it.world} ${it.x} ${it.y} ${it.z}" }
        }
    }

    get("/worlds/{world}/gamerules", "Every game rule with its type, value, and default") {
        main { gameRules(world()) }
    }

    patch<Map<String, JsonPrimitive>, List<GameRuleView>>(
        "/worlds/{world}/gamerules", "Set game rules", Scope.WORLD_WRITE,
        description = "The body maps rule names to values: `{ \"keep_inventory\": true, \"players_sleeping_percentage\": 100 }`. All rules are checked before any changes.",
    ) { rules ->
        if (rules.isEmpty()) badRequest("Name at least one rule")
        main {
            val world = world()
            val parsed = rules.map { (name, value) -> rule(name) to value }.map { (rule, value) -> rule to typed(rule, value) }
            parsed.forEach { (rule, value) ->
                @Suppress("UNCHECKED_CAST")
                world.setGameRule(rule as GameRule<Any>, value)
            }
            auditTarget = "${world.name}: " + parsed.joinToString { "${it.first.key.key}=${it.second}" }
            gameRules(world)
        }
    }

    get("/worlds/{world}/border", "World border") {
        main { border(world()) }
    }

    patch<BorderPatch, Border>("/worlds/{world}/border", "Resize or move the world border", Scope.WORLD_WRITE) { patch ->
        main {
            val world = world()
            auditTarget = world.name
            val border = world.worldBorder
            if (patch.centerX != null || patch.centerZ != null) border.setCenter(patch.centerX ?: border.center.x, patch.centerZ ?: border.center.z)
            patch.size?.let { size ->
                if (size < 1 || size > border.maxSize) badRequest("size must be between 1 and ${border.maxSize}")
                val seconds = patch.transitionSeconds ?: 0
                if (seconds > 0) border.changeSize(size, seconds * 20) else border.size = size
            }
            patch.damageAmount?.let { border.damageAmount = it }
            patch.damageBuffer?.let { border.damageBuffer = it }
            patch.warningDistance?.let { border.warningDistance = it }
            patch.warningTimeTicks?.let { border.warningTimeTicks = it }
            border(world)
        }
    }
}

private fun serverSpawn(server: Server): ServerSpawn {
    val world = server.respawnWorld
    val spawn = world.spawnLocation
    return ServerSpawn(
        world = world.name,
        key = world.key.asString(),
        x = spawn.blockX, y = spawn.blockY, z = spawn.blockZ,
        yaw = spawn.yaw, pitch = spawn.pitch,
        respawnRadius = world.getGameRuleValue(GameRules.RESPAWN_RADIUS) ?: 0,
        spawnProtection = server.spawnRadius,
    )
}

fun worldTime(world: World): WorldTime {
    val time = world.time % 24_000
    // Bukkit refreshes isDayTime on the next tick, so right after a time change it would be stale.
    val isDay = time !in 13_000 until 23_000
    return WorldTime(
        dayTime = world.time,
        fullTime = world.fullTime,
        gameTime = world.gameTime,
        day = world.fullTime / 24_000 + 1,
        isDay = isDay,
        moonPhase = moonPhases.getOrElse(world.moonPhase.ordinal) { world.moonPhase.name.lowercase() },
        fixedTime = world.isFixedTime,
        ticksUntilNight = if (world.isFixedTime) null else ticksUntilNight(time),
        // isBedWorks follows the sky's darkness, which catches up a tick after a time change; the clock doesn't lag.
        canSleep = world.environment == World.Environment.NORMAL && canSleep(time, world.hasStorm(), world.hasStorm() && world.isThundering),
    )
}

fun weather(world: World): Weather = Weather(
    state = when {
        // The thunder flag can outlive the rain; without rain there is no storm.
        world.hasStorm() && world.isThundering -> "thunder"
        world.hasStorm() -> "rain"
        else -> "clear"
    },
    raining = world.hasStorm(),
    thundering = world.hasStorm() && world.isThundering,
    weatherDurationTicks = world.weatherDuration,
    thunderDurationTicks = world.thunderDuration,
    clearWeatherDurationTicks = world.clearWeatherDuration,
)

/** Players in [world] this client may see: vanished ones count only for clients that see them. Server thread only. */
private fun PaperCall.visiblePlayers(world: World) = world.players.count { !hides(it) }

private fun worldView(world: World, admin: Boolean, players: Int) = WorldView(
    name = world.name,
    key = world.key.asString(),
    environment = world.environment.name.lowercase(),
    seed = if (admin) world.seed.toString() else null,
    time = worldTime(world),
    weather = weather(world),
    difficulty = world.difficulty.name.lowercase(),
    hardcore = world.isHardcore,
    pvp = world.pvp,
    spawn = world.spawnLocation.view(),
    border = border(world),
    gameRules = gameRules(world).associate { it.name to it.value },
    players = players,
    loadedChunks = world.chunkCount,
    entities = world.entityCount,
    tileEntities = world.tileEntityCount,
    minHeight = world.minHeight,
    maxHeight = world.maxHeight,
    seaLevel = world.seaLevel,
    viewDistance = world.viewDistance,
    simulationDistance = world.simulationDistance,
)

private fun WorldPatch.apply(world: World) {
    // Validate everything first, so a bad field doesn't leave half the patch applied.
    val difficulty = difficulty?.let { name -> Difficulty.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: badRequest("difficulty must be peaceful, easy, normal, or hard") }
    if (weather != null && weather !in setOf("clear", "rain", "thunder")) badRequest("weather must be clear, rain, or thunder")
    if (dayTime != null && dayTime!! !in 0..23_999) badRequest("dayTime must be 0–23999; use fullTime or addTime for more")
    listOfNotNull(weatherDurationTicks, thunderDurationTicks, clearWeatherDurationTicks).forEach { if (it < 0) badRequest("Durations can't be negative") }

    dayTime?.let { world.time = it }
    fullTime?.let { world.fullTime = it }
    addTime?.let { world.fullTime = world.fullTime + it }
    when (weather) {
        "clear" -> {
            // The clear timer alone stops the rain only on the next tick; stop it now so the answer is current.
            world.setStorm(false)
            world.isThundering = false
            world.clearWeatherDuration = clearWeatherDurationTicks ?: weatherDurationTicks ?: (12_000..180_000).random()
        }
        "rain" -> {
            world.setStorm(true)
            world.isThundering = false
            world.weatherDuration = weatherDurationTicks ?: (12_000..24_000).random()
        }
        "thunder" -> {
            world.setStorm(true)
            world.isThundering = true
            world.weatherDuration = weatherDurationTicks ?: (3_600..15_600).random()
            world.thunderDuration = thunderDurationTicks ?: world.weatherDuration
        }
        null -> {
            weatherDurationTicks?.let { world.weatherDuration = it }
            thunderDurationTicks?.let { world.thunderDuration = it }
            clearWeatherDurationTicks?.let { world.clearWeatherDuration = it }
        }
    }
    difficulty?.let { world.difficulty = it }
    pvp?.let { world.pvp = it }
    // The four-number setter zeroes the pitch; keep the one the point has.
    spawn?.let { world.setSpawnLocation(Location(world, it.x.toDouble(), it.y.toDouble(), it.z.toDouble(), it.angle, world.spawnLocation.pitch)) }
}

private fun rule(name: String): GameRule<*> =
    GameRule.values().firstOrNull { it.key.key.equals(name, ignoreCase = true) || it.name.equals(name, ignoreCase = true) }
        ?: badRequest("Unknown game rule \"$name\"", "unknown_gamerule")

private fun typed(rule: GameRule<*>, value: JsonPrimitive): Any = when (rule.type) {
    java.lang.Boolean::class.java -> value.booleanOrNull ?: badRequest("${rule.key.key} takes true or false")
    java.lang.Integer::class.java -> value.intOrNull?.takeIf { !value.isString } ?: badRequest("${rule.key.key} takes a whole number")
    else -> badRequest("${rule.key.key} has a type WorldAPI can't set")
}

private fun json(value: Any?): JsonPrimitive = when (value) {
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    else -> JsonPrimitive(value?.toString())
}

private fun gameRules(world: World): List<GameRuleView> = GameRule.values()
    .filter { world.isEnabled(it) }
    .map { rule ->
        GameRuleView(
            name = rule.key.key,
            type = if (rule.type == java.lang.Boolean::class.java) "boolean" else "integer",
            value = json(world.getGameRuleValue(rule)),
            default = json(world.getGameRuleDefault(rule)),
        )
    }
    .sortedBy { it.name }

private fun border(world: World) = world.worldBorder.let {
    Border(it.size, Position(it.center.x, 0.0, it.center.z), it.damageAmount, it.damageBuffer, it.warningDistance, it.warningTimeTicks, it.maxSize)
}

