package com.mairwunnx.worldapi.routes

/** Every REST endpoint on the mods, in the order the OpenAPI document lists their groups, as on Paper. */
object Routes {
    val all = serverRoutes + startupRoutes + shellRoutes + accessRoutes + worldRoutes + searchRoutes + blockRoutes + containerRoutes + changeRoutes + undoRoutes + entityRoutes + worldEffectRoutes +
        playerRoutes + inventoryRoutes + playerDataRoutes + statsRoutes + recipeRoutes + registryRoutes + eventRoutes + fileRoutes + manageRoutes + webhookRoutes + scriptRoutes + extensionRoutes
}
