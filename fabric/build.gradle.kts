import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("net.fabricmc.fabric-loom")
    id("com.gradleup.shadow")
}

val minecraft = "26.4.1"
val loader = "0.20.1"
val fabricApi = "0.170.1+26.4.1"

// Once the mods are released, each platform's jar carries its name, as “Platforms” in CLAUDE.md says.
base {
    archivesName = "worldapi-fabric"
}

// Game tests ask WorldAPI on a real server with real players (`./gradlew :fabric:runGameTest`);
// `./gradlew :fabric:runClientGameTest` opens singleplayer worlds in a game window. They live in `src/gametest` as a mod
// of their own, so the release jar doesn't carry them.
fabricApi {
    configureTests {
        createSourceSet = true
        modId = "worldapi_gametest"
        enableGameTests = true
        enableClientGameTests = true
        eula = true
    }
}

// The game tests are modcore's, shared with NeoForge; Fabric API's `GameTest` stands in for the annotation they name.
kotlin.sourceSets.named("gametest") {
    kotlin.srcDir(project(":modcore").file("src/gametest/kotlin"))
}
// So is the test mod's expansion, named in its META-INF/services.
sourceSets.named("gametest") {
    resources.srcDir(project(":modcore").file("src/gametest/resources"))
}

// What goes into the jar besides the mod's own classes: modcore, core, the expansion API, and core's libraries,
// relocated as on Paper. The expansion API stays where it is: other mods compile against it.
val shade: Configuration = configurations.create("shade")
val nested: Configuration = configurations.create("nested")
val sqlite = "3.55.0.0"

dependencies {
    minecraft("com.mojang:minecraft:$minecraft")
    implementation("net.fabricmc:fabric-loader:$loader")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricApi")
    // The game brings SLF4J and pins its version; Ktor and Exposed log through the game's.
    implementation(project(":core")) { exclude(group = "org.slf4j") }
    // Without its Minecraft: the game comes from Loom here.
    implementation(project(":modcore")) { isTransitive = false }
    implementation("net.kyori:adventure-text-minimessage:5.2.0")
    implementation("net.kyori:adventure-text-serializer-gson:5.2.0") { exclude(group = "com.google.code.gson") }
    shade(project(":core")) {
        exclude(group = "org.slf4j")
        // Java scripts run on Paper only, so the compiler stays out.
        exclude(group = "org.eclipse.jdt")
    }
    shade(project(":modcore")) { isTransitive = false }
    shade("net.kyori:adventure-text-minimessage:5.2.0")
    shade("net.kyori:adventure-text-serializer-gson:5.2.0") { exclude(group = "com.google.code.gson") }
    // The game has no SQLite driver. It loads native code by its own package name, so it goes in whole, as a jar in the
    // jar (see shadowJar): Fabric Loader picks the newest copy when another mod carries one too.
    implementation("org.xerial:sqlite-jdbc:$sqlite")
    nested("org.xerial:sqlite-jdbc:$sqlite") { isTransitive = false }
    // Optional: a permissions mod's answer for /worldapi, asked only when it's loaded.
    compileOnly("me.lucko:fabric-permissions-api:0.7.2")
}

kotlin {
    jvmToolchain(25)
}

// The admin panel, built once by paper's `buildPanel` and served by every platform's jar under /admin. `-PskipPanel`
// leaves it out, as on Paper.
evaluationDependsOn(":paper")
val skipPanel = providers.gradleProperty("skipPanel").isPresent
val panel = project(":paper").tasks.named("buildPanel")

// Fabric Loader loads only mods from a jar in the jar, so the driver gets the descriptor Loom's `include` would give it.
abstract class NestedMod : DefaultTask() {
    @get:InputFiles
    abstract val library: ConfigurableFileCollection

    @get:Input
    abstract val descriptor: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        val jar = library.singleFile
        ZipOutputStream(output.get().asFile.outputStream()).use { out ->
            ZipFile(jar).use { zip ->
                for (entry in zip.entries()) {
                    if (entry.name == "fabric.mod.json") continue
                    out.putNextEntry(ZipEntry(entry.name))
                    zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
            out.putNextEntry(ZipEntry("fabric.mod.json"))
            out.write(descriptor.get().toByteArray())
            out.closeEntry()
        }
    }
}

val sqliteMod = tasks.register<NestedMod>("sqliteMod") {
    library.from(nested)
    descriptor = "{\"schemaVersion\":1,\"id\":\"org_xerial_sqlite-jdbc\",\"version\":\"$sqlite\",\"name\":\"sqlite-jdbc\",\"custom\":{\"fabric-loom:generated\":true}}"
    output = layout.buildDirectory.file("sqlite-mod/sqlite-jdbc-$sqlite.jar")
}

tasks {
    processResources {
        if (!skipPanel) from(panel) { into("admin") }
        val versions = mapOf("version" to project.version.toString(), "minecraft" to minecraft, "loader" to loader, "sqlite" to sqlite)
        inputs.properties(versions)
        filesMatching("fabric.mod.json") {
            expand(versions)
        }
        from(rootProject.file("media/icon.png")) { into("assets/worldapi") }
    }

    // Kotlin and the libraries go inside, relocated, so players need no Kotlin mod and nothing clashes with a mod that
    // ships its own copy.
    shadowJar {
        archiveClassifier = ""
        configurations = listOf(shade)
        from(sqliteMod) { into("META-INF/jars") }
        listOf(
            "kotlin", "kotlinx", "io.ktor", "com.charleskorn.kaml", "it.krzeminski.snakeyaml", "okio", "net.thauvin", "com.typesafe.config", "org.tomlj", "org.antlr.v4",
            "org.jetbrains.exposed", "com.zaxxer.hikari", "org.postgresql", "org.mariadb.jdbc", "net.kyori",
        ).forEach { relocate(it, "com.mairwunnx.worldapi.libs.$it") }
        mergeServiceFiles()
        // kotlinx-coroutines' debugger probes sit outside any package and would clash with another copy.
        exclude("META-INF/*.kotlin_module", "META-INF/versions/*/module-info.class", "module-info.class", "_COROUTINE/**", "DebugProbesKt.bin")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC")
        dependencies {
            exclude(dependency("org.jetbrains:annotations"))
            exclude(dependency("org.checkerframework:.*"))
        }
    }

    // The jar without Kotlin wouldn't load; the shaded one is the mod.
    jar {
        archiveClassifier = "slim"
    }

    assemble {
        dependsOn(shadowJar)
    }

    // A game that hangs is killed, and the run fails. NeoForge's tests may run at the same time, on a port of their own.
    matching { it.name == "runGameTest" || it.name == "runClientGameTest" }.configureEach {
        timeout = Duration.ofMinutes(10)
        (this as JavaExec).systemProperty("worldapi.port", "8121")
    }
}
