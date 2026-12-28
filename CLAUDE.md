# WorldAPI: notes for AI agents

A Paper 26.4.1 plugin, and a Fabric and NeoForge mod for dedicated servers and singleplayer worlds, that serves the game's state over REST and a WebSocket: worlds, players, statistics, events, and admin actions, plus Java scripts (Paper only) for those with the `code` permission, configs and logs as files, and an admin panel at `/admin`. README.md shows it off; the GitHub wiki explains it for humans, so read it first. Two things depend on it: the MCP server in MairwunNx/minecraft-mcp, and the Moonlands site in MairwunNx/minecraft. Other plugins share their data through it with the expansion API, `com.mairwunnx:worldapi-expansion` on Maven Central.

## Talking to the owner

- Reply in Russian, address the owner as «вы». Quotes «ёлочки», nested „лапки“, an em dash with spaces « — ».
- Code, comments, commit messages, and README.md are in English: curly quotes, an en dash with spaces (never an em dash glued to the words or a hyphen as a dash), and no semicolon between clauses: a full stop, a comma, or a colon instead.

## How it fits together

| Module | What it holds |
|---|---|
| `expansion/` | The expansion API, plain Java without dependencies (see “The expansion API”) |
| `core/` | What doesn't touch Bukkit: the config, the store, the models, permissions, `/files`' rules, the WebSocket protocol, the panel's accounts and icons. No game imports; it builds on `expansion` and carries the libraries |
| `paper/` | The plugin: everything that calls Bukkit or Paper, the routes, the listeners, the HTTP server and the hub (they still reach `WorldApi`, which holds the Bukkit server), and the tests that need Bukkit's types. Its shaded jar is the only one released |
| `modcore/` | The mods' game side, compiled against NeoForm as in Allay and Red Bull: `ModApi`, `Runtime` (one per server the game runs, built at start and closed at stop), the world routes written against the game's classes, `Hooks` and the mixins that feed events, `/worldapi` with Brigadier, `Discovery`, and `Loader`, which each mod fills |
| `fabric/`, `neoforge/` | Thin adapters: the entry, the loader's events to `Hooks`, the mod list, permissions, and the config folder |

The packages stay the same in every module, so a class moves between `core` and `paper` without a change to its imports. A class goes to `core` once nothing in it, and nothing it uses, needs Bukkit; the compiler says when it does. The paths below are packages under `com.mairwunnx.worldapi`, in `core` or `paper`; `modcore` mirrors `paper`'s routes in the same packages.

A world route keeps one declaration per platform: `routes/PaperEndpoints.kt` lists Paper's for `PaperApi`, `routes/ModEndpoints.kt` the mods' for `ModApi`, and core's routes serve both. `ParityTest` in `modcore` builds the OpenAPI document from the mods' list and fails on any difference from `docs/openapi.json`, so a changed endpoint changes on both platforms in the same commit. `docs/mods.md` holds the mods' design: the lifecycle, data per world, world names, singleplayer, and security on localhost.

| Path | What it does |
|---|---|
| `WorldApiPlugin.kt`, `core/` | Startup and shutdown; `MainThread.kt` runs Bukkit calls on the server thread, with a timeout |
| `config/` | `config.yml` through kaml in strict mode; an unknown key is an error, not a silent default |
| `api/` | Ktor server, the endpoint DSL, auth, permissions and groups (`Scope.kt`), rate limits, trusted proxies, the HTTPS warning (`Exposure.kt`), and the OpenAPI generator |
| `files/` | `/files`: which paths may be read or written (`ServerFiles`), paged and grep reads, downloads (a file as it is, the rest as a zip streamed by `ServerFiles.zip`), writes with backups, and key edits in YAML, .properties, and JSON (`ConfigValues`) |
| `routes/` | One file per area; each endpoint declares its permission (and `orScopes`, `also` where they apply), so the router and `docs/openapi.json` come from the same list |
| `events/` | `Topic` (every stream and its privacy), listeners, the sampler for state topics, snapshots, and `Visibility`, which strips what anonymous clients mustn't see |
| `ws/` | The WebSocket hub: per-client outboxes, state topics coalesce, event topics drop the oldest |
| `stats/` | Statistics from live players and the stats files, leaderboards, aggregates |
| `store/` | Event history, sessions, audit log, experience: Exposed DSL over HikariCP on SQLite, PostgreSQL, or MySQL/MariaDB. Writes queue on one thread; reads wait for the writes queued before them. Table and column names stay as 1.x made them in SQLite |
| `plan/` | The section on Plan's pages. Plan is optional: its classes load only when it's enabled, and it calls the extension from its own threads, so it reads only thread-safe state |
| `bukkit/Vanish.kt` | `Player.isVanished` (the `vanished` metadata vanish plugins set, server thread only) and `Vanished`, the thread-safe set the server thread refreshes every 5 ticks for code off it |
| `extensions/` | Other plugins' data: `Expansions` (the host of both expansion APIs), `ExpansionServices` (API 2's `META-INF/services`, Kotlin objects included) and `ExpansionPlugins` (reads them in every plugin and drops a stopped plugin's expansions), `Extensions` (their namespaces and resources), `JsonValues` (their records and plain values as JSON), `Schemas` (their records as JSON Schema); `routes/ExtensionRoutes.kt` serves them, and their topics are `Topic.extension` |
| `commands/` | The command catalog (`GET /server/commands`): `CommandCatalog` in `core` searches and caches it without game imports, so the mods can fill it from their own command tree; `PaperCommands` reads Paper's command map, owners through `PluginIdentifiableCommand` or the namespace, Brigadier commands' usage from the game's dispatcher, and clears the cache when a plugin is enabled or disabled |
| `tokens/`, `command/` | Issued tokens (stored as SHA-256), the in-game token menu, `/worldapi` |
| `script/`, `paper/src/main/java/.../script/api` | Java scripts: compiled by the bundled ECJ, loaded by a filtered class loader, checked against blocked calls |
| `admin/` (Kotlin side in `admin/*.kt`) | The admin panel: React, Vite, shadcn/ui, TanStack Router and Query, built with Bun into the jar under `admin/`; `Panel.kt` serves it at `/admin` and holds the sign-in endpoints, `Accounts.kt` the accounts and sessions |

## Rules that keep it working

- Bukkit calls happen on the server thread through `core/MainThread.kt`; IO, the database, and network never do.
- Anonymous clients never get coordinates, inventories, addresses, or chat. A new topic or field declares its `Privacy` in `Topic.kt`, and `Visibility` must strip it for anonymous clients. Moonlands opens topics to anonymous visitors in its own config, so check what a new field would show there.
- A token or account whose permissions resolve to none gets nothing; only the WebSocket waiting for its first message passes `guard` without permissions. Anonymous clients are told by their `ip:` key, never by name.
- The command catalog needs `commands:read` (or `server:console`), never anonymous access, and stays out of `viewer`: Moonlands' `monitoring` token is `viewer` plus logs and the host, and it mustn't grow.
- Making or unmaking operators needs `server:console` (an operator runs `/worldapi`, which makes tokens with any permission), and `/server/commands` refuses any command naming a `worldapi.*` node. A new path to `isOp` or to permission nodes keeps both rules.
- Permissions live in `Scope.kt`; groups in config.yml `auth.groups`, with defaults in `Scope.defaultGroups` that the shipped config.yml must match (a test checks). Only `owner` has `files:write`, `code`, and `host:execute` by default; keep it so. `host:execute` is code on the host: shell commands, and writing, moving, or deleting programs (`ServerFiles.PROGRAMS`: jars, classes, scripts, native libraries), checked once in `requireWritable` on top of `files:write`. A permission added after a release goes into `Scope.added`, so groups kept as shipped gain it. Anyone grants only what they have (`canGrant`).
- `/files` reads any file of the server folder and writes any text, but never reaches WorldAPI's own folder (tokens, accounts, the database), its backups, `alsoOwn`, a link out of the server folder, outside `reach` in singleplayer, or what the owner lists in config.yml `files.hidden` (`Glob`): those don't list, read, or write. Binaries answer `binary_file` rather than lines. `logs/` needs `logs:read` and stays read-only, as do the files the server keeps in memory. Otherwise `files:read` gives every token holder every plugin's secrets, which is why the owner hides them, and `files:read` on WorldAPI's folder would give every permission through the tokens. A new rule goes into `ServerFiles` with a test in `FilesTest` (`FileRoutesTest` for the routes).
- Never log or print a token. The token menu shows a new one once, to the player who made it.
- Vanished players look offline to every client without `players:moderate`. A new endpoint or field that names or counts online players checks `ApiCall.hides` (or `seesVanished`) on the server thread; an event about a player goes through `EventBus`, which marks it `hidden` from `Vanished`, and the hub and history serve hidden events to `players:moderate` clients only. Counts inside events leave vanished players out for everyone.
- Other plugins share their data only through the expansion API (below). WorldAPI stores none of a plugin's data, only its `recorded` events. The older bridge, a `Function` in Bukkit's ServicesManager that took maps, was removed in 4.0.0 after Mo’Bosses 2.9.0 moved to the API; don't bring it back. Mo’Bosses' `/extensions/mobosses/leaderboards/kills` and `level` feed the Moonlands site, so keep `/extensions` serving what an expansion answers as it is.
- Statistics use vanilla ids, as in the stats files. Bukkit names some differently (PLAY_ONE_MINUTE is `minecraft:play_time`); map them in `vanillaKey`, or online players drop out of boards.
- A changed field the Moonlands site reads (`site/data.js` in MairwunNx/minecraft) can break the site. Add fields; don't rename or remove them.

## The expansion API

`expansion/` is `com.mairwunnx:worldapi-expansion`, the library other plugins and mods build against, on Maven Central since 1.0.0 (WorldAPI 3.4.0), and since 4.0.0 the only way in: resources and topics with types; the wiki's “Expansions” is its manual for authors, with examples in Kotlin and Java.

- **Plain Java, no dependencies, Java 21 bytecode**, so any plugin or mod can use it and WorldAPI's Kotlin stays private. Every WorldAPI jar carries its classes unrelocated through `core`'s `api(project(":expansion"))`; never relocate `com.mairwunnx.worldapi.expansion`, and authors use `compileOnly`. On Paper, a plugin sees them with `depend` or `softdepend` on WorldAPI, or as a Paper plugin with `join-classpath: true`; the smoke plugin checks the first, and both work.
- **Two APIs.** API 2 (`com.mairwunnx.worldapi.expansion.v2`, since 2.0.0) is what new code and our own plugins use, in Kotlin: an expansion is a class or a Kotlin `object` extending `Expansion(id, name, description)`, and its fields declare everything, the way Exposed declares a table's columns. API 1 (`com.mairwunnx.worldapi.expansion`, deprecated) stays as a compatibility layer for plugins built against it, and `Expansions.kt` hosts both.
- **What API 2 holds.** `Param<T>` (`integer`, `text`, `flag`, `choice`, `player`: a path takes it by name, a query through `Resource.query`, and the request reads it with `req[param]`), `Resource` (`publicly()`, `onServerThread()`, `returns`/`returnsListOf` for the schema; a handler answers with records, plain values, or a `CompletionStage`), `Event<T extends Record>` (`publicly()`, `recorded()`, `publish(data)`), `Action` (since 2.1: `action(...)` for `POST` and `remove(...)` for `DELETE` on `/extensions/<id>/<path>`, with `body(...)`, `query(...)`, a required `permission(...)`, and `onServerThread()`, while `place(...)` is a body's `Place` and `Param.required()` makes a missing value 400). A parameter is declared once per expansion, so a resource or an action that needs it otherwise says so on itself: `required(param)`, `orElse(param, value)`, `between(param, min, max)`, kept in `Overrides` and read by the host through `Rules`, `Request` (`get`, `anonymous()`, `seesCoordinates()`, `can(Permission)`), `PlayerRef` and `Place`, and `Registry` (the host's `bind`). Declarations happen while the expansion is built; `register()` freezes them. A handler's `IllegalArgumentException` answers 400, `NoSuchElementException` 404, anything else 502. Event data and typed answers are records (`@JvmRecord` in Kotlin): `Schemas` turns them into the JSON Schema `GET /extensions` lists.
- **Writing an expansion.** Keep each declaration on one line in Java and Kotlin, chained calls included: `val killed = event("boss.killed", BossKilled::class.java, "Players killed a boss").publicly().recorded()`. Wiki examples show Kotlin first, then Java.
- **No version check in API 2.** `requiresApi()` is API 1's. For API 2 the host catches `LinkageError` while it registers an expansion, which is when a too new expansion reaches a class or method this WorldAPI lacks, and logs that it needs a newer WorldAPI. API 1 expansions that ask for 1.0 or 2.x run.
- **Unlike Allay's.** Allay's expansions add tools the model calls; WorldAPI's share data clients read, so an expansion is a namespace of resources and topics, and it publishes events itself. The MCP server reaches every expansion through its `list_extensions` and `read_extension` tools without a change.
- **Its own version.** `ExpansionApi.VERSION` is the library's version and what API 1's `requiresApi()` returns; `expansion/CHANGELOG.md` its notes. Within a major the API only grows: a new method comes with a default, and nothing is removed or changes meaning.
- **Releasing** is its own workflow, `gh workflow run expansion.yml -R MairwunNx/minecraft-worldapi -f version=X.Y.Z`, after `ExpansionApi.VERSION` and `expansion/CHANGELOG.md` say that version. It signs with the `MAVEN_SIGNING_*` secrets, uploads through `scripts/central.py` with `publishingType=AUTOMATIC` (no draft to click) as `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD` (the Central token for `com.mairwunnx`), waits for `PUBLISHED` and repo1.maven.org, and tags `expansion-vX.Y.Z`. A version goes to Central once and stays.
- **Security.** An action is never anonymous (writes never are), needs the permission it names (the host refuses an expansion whose action names none, or one it doesn't know), and lands in the audit log through `HttpServer`'s writes. The routes take any permission at the door (`orScopes = Scope.entries`) and `act` checks the action's own. A resource is private unless the expansion calls `publicly()`, and then still hidden when the server's owner lists the namespace in `extensions.private`. Anonymous clients never get coordinates: `JsonValues` drops every `Place` from answers for clients without them, and an event's `Place` keys join `Topic.locationKeys` for that topic, so `Visibility` strips them. Events go through `EventBus` like WorldAPI's own: the first `PlayerRef` is the event's player, every other one goes into `ApiEvent.others`, and any of them vanished hides the event. A `player` parameter looks players up on the server thread and finds offline ones too, so it never tells who's online.
- **Finding expansions.** `ExpansionServices` reads `META-INF/services/com.mairwunnx.worldapi.expansion.v2.Expansion` itself, since `ServiceLoader` can't make a Kotlin `object`: an `INSTANCE` field first, then a public constructor without parameters. API 1's file still goes through `ServiceLoader`. On Paper `ExpansionPlugins` reads both in each plugin's jar; on the mods `ExpansionMods` reads them through the game's class loader, and each server's `Runtime` binds both hosts at start and unbinds them at stop.
- **Our plugins.** Mo’Bosses, Red Bull, Allay, and MoAFKs build against the expansion API, still API 1. Each moves to Kotlin and API 2 once 2.0.0 is on Maven Central.

## Changing endpoints

1. Change the route and its data classes.
2. `WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test` rewrites `docs/openapi.json`; a stale document fails the tests.
3. In minecraft-mcp, `npm run generate` and fix what the typecheck flags.
4. Describe it on the matching API page of the wiki.

## Building and testing

- `./gradlew build` runs every module's tests, the game tests on both loaders (`modcore/src/gametest`, through `:fabric:runGameTest` and `:neoforge:runGameTestServer`, on their own ports), and builds the jars: `worldapi-paper-dev.jar`, `worldapi-fabric-dev.jar`, `worldapi-neoforge-dev.jar`; Java 25. Tests that need Bukkit's types live in `paper/src/test`, the mods' parity test in `modcore/src/test`, the rest in `core/src/test` and `expansion/src/test`.
- A game test that waits on WorldAPI's HTTP answer, the store, or any other thread sets `maxTicks = Api.TICKS` (30 seconds): ticks measure the game, and a busy CI runner warming Ktor up can take seconds. `succeedWhen` checks every tick, so a passing test still ends at once.
- The singleplayer client tests open a real game window and two worlds one after the other: `./gradlew :fabric:runClientGameTest :neoforge:runClientGameTest`. They check that WorldAPI answers on `127.0.0.1`, frees its port on leaving, and serves the second world's own data; run them after a change to `modcore/Runtime`, `Discovery`, or the lifecycle.
- There is no MockBukkit for Paper 26.4.1; tests use the small fakes in `paper/src/test`. Anything that needs a real server goes to a local Paper in Docker (the compose snippet on the wiki's “Installation” page).
- Dependencies are shaded and relocated under `com.mairwunnx.worldapi.libs`. The SQLite driver comes from Paper; the PostgreSQL and MariaDB drivers are relocated too, so the store passes Hikari their class names from class references. `WORLDAPI_TEST_DATABASES=postgresql://u:p@host:port/db,mysql://...` runs `StoreTest` against real servers.

## Checking a change

1. `./gradlew build`: the tests and the jar.
2. A real Paper with the jar, started and stopped by the script, which fails on any error about the plugin:
   ```sh
   ./gradlew :paper:smokeJar
   python3 -I .claude/scripts/paper_smoke.py --game 26.4.1 --plugin paper/build/libs/worldapi-paper-dev.jar --plugin paper/build/libs/worldapi-smoke.jar --modrinth plan --check .claude/scripts/worldapi_checks.py --expect "Listening on .* endpoints" --expect "Registered extension: WorldAPI" --expect "shares smoke_found: 1 resources" --expect "shares smoke_code: 1 resources, 1 topics, 1 actions" --expect "shares smoke_legacy: 1 resources" --expect "Published ping: true" --ignore 'Plan\] Failed to enable geolocation'
   ```
   `--check .claude/scripts/worldapi_checks.py` gives WorldAPI a `config.yml` with a token, a free port, and `shell.enabled` before the start, then calls the endpoints once the server is up: `/server`'s `phase`, the startup report, writes with `dryRun`, the tree, search, uploads, operations, zips, and the shell. A new endpoint an agent relies on gets a check there.
   `worldapi-smoke.jar` (`paper/src/smoke`, never released) is a Kotlin expansion plugin with its own Kotlin inside: an API 2 `object` WorldAPI finds through `META-INF/services`, one it registers in code with an event it publishes on the first tick and an action, and an API 1 expansion in Java that checks the compatibility layer.
   Pass `--game` the version the project targets, and `--build` to pin a Paper build. The script downloads Paper and Modrinth plugins into `~/.cache/paper-smoke` and keeps the server folder when something fails.
   The mods' dedicated servers, the same way:
   ```sh
   python3 -I .claude/scripts/fabric_smoke.py --game 26.4.1 --mod fabric/build/libs/worldapi-fabric-dev.jar --modrinth fabric-api --check .claude/scripts/worldapi_checks.py --expect "Listening on .* endpoints"
   python3 -I .claude/scripts/neoforge_smoke.py --game 26.4.1 --mod neoforge/build/libs/worldapi-neoforge-dev.jar --check .claude/scripts/worldapi_checks.py --expect "Listening on .* endpoints"
   ```
   Plan reports a failing extension method only as a warning and a file in `plugins/Plan/logs/`, which the script doesn't catch: after a change to `plan/`, add `--keep` and check that folder is empty. Player values appear only once a player joins.
3. Endpoints and the WebSocket need a running server to call: the Docker compose snippet on the wiki's “Installation” page, then `curl` with the admin token from its `config.yml`. After a release reaches Moonlands, `curl -s https://minecraft.mairwunnx.com/worldapi/api/v1/server` shows its `worldApiVersion`, and the site and `scripts/live-check.mjs` in minecraft-mcp read it.

## Admin panel

- `admin/` is a React app on the same stack as Allay's panel (`~/c/personal/allay/server/admin`): Vite, TypeScript, shadcn/ui and Tailwind, TanStack Router and Query, react-hook-form and zod, Recharts, react-i18next, CodeMirror for configs. Every visible string sits in `src/locales/en.json`.
- It calls the public API with the session cookie, never a token. Types come from `docs/openapi.json`: `bun run generate` writes `src/api/generated/` (git-ignored), and every build runs it first, so a changed endpoint fails the panel's typecheck. openapi-typescript needs TypeScript 5's API, so it lives in `admin/scripts/openapi/` with its own lockfile.
- Writes send `X-WorldAPI-Panel: 1`, or WorldAPI answers 403 `csrf`. The page takes its API path from the `worldapi-api` meta tag WorldAPI injects and its assets from the `<base>`, so it works under any prefix (`/worldapi/admin/` on Moonlands). The CSP allows nothing from elsewhere: no CDNs, no inline scripts, fonts bundled, and `z.config({ jitless: true })` keeps zod from probing `eval`.
- Pages hide what `/auth/me`'s permissions don't allow; WorldAPI checks again on every call.
- Gradle's `buildPanel` runs `bun install --frozen-lockfile` and `bun run build` into `paper/build/admin-dist`, and `paper`'s `processResources` puts it in the jar. Bun must be on the PATH; `./gradlew build -PskipPanel` builds without the panel, and `/admin` then says so. CI installs Bun with `oven-sh/setup-bun`.
- Item icons come from `GET /icons/{key}` (`admin/Icons.kt`): WorldAPI downloads the game client for the server version from Mojang into `plugins/WorldAPI/cache` on first use. Never put Mojang textures in the repo or the jar.
- `cd admin && bun run dev` serves it with hot reload and passes `/api` and the WebSocket through to a local server on 8110.
- Checking a change: `cd admin && bun run typecheck`, then `./gradlew build`, a local Paper with the jar, and the panel in a headless browser at 1366 and 360 px wide: no console errors, no CSP reports, nothing scrolls sideways. The browser's own “Failed to load resource” lines for answers WorldAPI means to give, like 400 `invalid_syntax` from a dry run or 409 `file_exists`, don't count: the panel shows those to the user. A test account can go straight into `plugins/WorldAPI/worldapi.db` (`accounts`, the password as `pbkdf2$600000$<salt hex>$<hash hex>`) while the server is stopped; `/worldapi admin` refuses the console on purpose.

## Autopilot

`.github/workflows/autopilot.yml` runs Claude every Monday at 03:00 UTC: `/update-deps`, then `/update-minecraft`, a fix for whatever they break, a push to `master`, and the “Release” workflow with every store when what the project ships changed. The release's `deploy` job then starts Moonlands' `ship-plugin.yml` with the `FAMILY_ACTIONS_TOKEN` secret, and Claude puts the jar on the server there. The run itself needs the `CLAUDE_CODE_OAUTH_TOKEN` secret. “Autopilot” in `~/c/personal/minecraft/CLAUDE.md` explains the family's runs. A session with the owner still releases only when the owner asks.

## Versions

Where the versions live, for `/update-deps` and `/update-minecraft` (both in `.claude/skills/`, the same files in every project of the family):

- The game: `io.papermc.paper:paper-api` (three times: `compileOnly`, `testImplementation`, and `smokeCompileOnly`), `gameVersions` (Modrinth) and `platformVersions` (Hangar) in `paper/build.gradle.kts`, and `api-version` in `paper/src/main/resources/paper-plugin.yml` and `paper/src/smoke/resources/plugin.yml`. The mods: `neoFormVersion` in `modcore/build.gradle.kts`, `minecraft`, `loader`, `fabricApi`, and `fabricKotlin` in `fabric/build.gradle.kts`, `minecraft` and `neoforgeVersion` in `neoforge/build.gradle.kts`.
- Java: `jvmToolchain` in every Kotlin module's build file, the toolchain in `expansion/build.gradle.kts` (its bytecode stays at `release = 21`); CI's `setup-java` in `.github/workflows/`.
- Gradle in `gradle/wrapper/gradle-wrapper.properties`; Kotlin and the Gradle plugins (ModDevGradle and Loom among them) in the root `build.gradle.kts`; libraries, the JDBC drivers and ECJ among them, in `core/build.gradle.kts`, Paper-only ones in `paper/build.gradle.kts`, JUnit in each module.
- The admin panel: `admin/package.json` and `admin/bun.lock` (`bun update` there); openapi-typescript and its TypeScript 5 in `admin/scripts/openapi/package.json`; Bun itself in `oven-sh/setup-bun` in `.github/workflows/`.
- Plan: `compileOnly("com.djrapitops:plan-api:…")` from `repo.playeranalytics.net`, never shaded. Use only what the Plan servers run offers: graphs and statistics (`DATA_EXTENSION_GRAPH_API`, `DATA_EXTENSION_STATISTICS_API`) need a Plan newer than 5.8.

## Docs

- README.md and README.RU.md are the shop window: badges, a pitch, “What you get”, “Get started” in three steps, links into the wiki, and “Related projects” (the same list in every project of the family). No install alternatives, config, API, build, stack, AI, or License sections. Change both together.
- MODRINTH.md is the store page, synced to Modrinth by the release workflow and to Hangar, with a line pointing Fabric and NeoForge players to Modrinth after the pitch: the pitch, “What you get”, “Get started”, a link to the wiki, and “Related projects”; no Moonlands banner.
- The GitHub wiki is the manual, English only: installation, first steps, tokens and permissions, the panel, configuration, the reverse proxy, security, monitoring, MCP, FAQ, the REST API by area, the WebSocket, extensions (“Extensions” for what clients read, “Expansions” for plugin authors), Java scripts, and developer pages. Clone `https://github.com/MairwunNx/minecraft-worldapi.wiki.git`, edit, and push to `master`. A new endpoint, topic, config key, or permission goes on its wiki page in the same session; endpoint tables follow `docs/openapi.json`. The wiki names the game version and Java in “Installation” and “Development”, so `/update-minecraft` changes them there too.
- Internals stay out of the READMEs; this file and the wiki's developer pages keep them.

## Releasing and Moonlands

1. Add a “## X.Y.Z” section to CHANGELOG.md, written for server owners. After a change that reaches what the project ships, add it to CHANGELOG.md in the same push: under the topmost “## X.Y.Z” section while that version isn't released (`gh release view vX.Y.Z` fails), or under a new section with the next version: patch for fixes, minor for features, major for breaking changes. A release then needs only the workflow, and the workflow runs only when the owner asks.
2. Run the “Release” workflow: `gh workflow run release.yml -R MairwunNx/minecraft-worldapi -f version=X.Y.Z -f modrinth=true -f hangar=true -f curseforge=true`. Its `changelog` field overrides the CHANGELOG.md section. It builds with `-PreleaseVersion`, tags `vX.Y.Z`, and attaches `paper/build/libs/worldapi-X.Y.Z.jar` to a GitHub release. Nothing in the repo holds the version; local and CI builds are `dev`. The expansion API releases apart (see “The expansion API”); a WorldAPI release needs it only when the API changed, and then the library goes first.
3. Modrinth: project `worldapi` (id `Q5IDSOEP`), submitted for review on 2026-10-13. `./gradlew :paper:modrinthSyncBody` syncs MODRINTH.md as the description, and `scripts/modrinth_mods.py` uploads every jar through Modrinth's v3 API: Paper's as `X.Y.Z+paper`, marked `server_only`, and the mods as `X.Y.Z+fabric` (with Fabric API required) and `X.Y.Z+neoforge`, marked `client_or_server` (with `worldapi.mods` off, Paper's alone as `X.Y.Z`). Minotaur can't set a version's `environment`, and while the project is in review Modrinth refuses a version without it (“project cannot have required validation nags while in review”, which 4.3.2+paper, uploaded through Minotaur, still lacks). It skips versions already there. Hangar: project `MairwunNx/WorldAPI`; `./gradlew publishPluginPublicationToHangar` adds a version to the Release channel for Paper 26.4.1 that links to the GitHub release jar, since the jar is over Hangar's 15 MB limit; `:paper:syncAllPluginPublicationPagesToHangar` then syncs the page from MODRINTH.md. Both use secrets (`MODRINTH_TOKEN`, `HANGAR_TOKEN`) that also sit in `~/.secrets/cloud.env`; never put them in the repo. The Hangar key (made 2026-10-13 with `create_version`) uploads versions; project settings, the page, and the icon are edited on the site.
4. To put it on Moonlands, follow “Shipping a plugin or backend update” in `~/c/personal/minecraft/CLAUDE.md` (MairwunNx/minecraft). That file also says when a restart may happen without asking.

Why the build looks the way it does: `paper-plugin.yml` because WorldAPI is Paper-only and gets an isolated class loader and Brigadier commands; dependencies shaded so the jar works offline and can't clash with FAWE, BlueMap, Plan, or TAB; ECJ unrelocated because it finds its message bundles by package name; the SQLite driver left to Paper; JDBC drivers named through class references so the relocation holds.

## CurseForge

The plugin is project `1766131` (Bukkit Plugins, on dev.bukkit.org) and the mods project `1766173` (Mods, on minecraft.curseforge.com), MIT, created by the owner on authors.curseforge.com on 2026-10-25: CurseForge has no API to create a project. The “Release” workflow's `curseforge` switch, off by default, runs `scripts/curseforge.py` for each jar after the build, with Fabric API as required projects of the Fabric file; it takes the game version from the build files and looks up CurseForge's ids by name. The step may fail without failing the release, so the deploy to Moonlands still runs: when CurseForge doesn't know a new game version yet, upload the jars later with the same script, as the step does. Settings, the icon, and the page are edited on the site; the mods’ page is MODRINTH.md without the Paper parts, and each page links to the other. The token is the `CURSEFORGE_TOKEN` secret, also in `~/.secrets/cloud.env`; never put it in the repo.

## Platforms

How the family ships a project to more than one platform. A project that builds only for Paper keeps its jar's present name until it gains a second platform, so links and Moonlands' `jars.txt` keep working.

- **Modules.** One Gradle module per platform, `paper/`, `fabric/`, `neoforge/`, next to a `core/` module with what they share: the rules as plain Kotlin without game imports, data, and assets. A project with both mods adds `modcore/`, the game without a loader, compiled against NeoForm and packed into both mods' jars, so `fabric/` and `neoforge/` stay thin adapters (Allay and Red Bull do; their game tests live in `modcore/src/gametest` and run on both loaders). Every module builds from one version, and one release ships them all.
- **Jars.** `<name>-paper-X.Y.Z.jar`, `<name>-fabric-X.Y.Z.jar`, and `<name>-neoforge-X.Y.Z.jar`, each attached again without the version, so `releases/latest/download/<name>-<platform>.jar` always fetches the newest.
- **Modrinth.** One project for every platform. Each platform is its own version, numbered `X.Y.Z+paper`, `X.Y.Z+fabric`, or `X.Y.Z+neoforge`, with its own loaders and dependencies; a mod's version says it runs on the client and the server.
- **Hangar.** Paper only, numbered `X.Y.Z`.
- **CurseForge.** Two projects, since one holds a single class: Paper's jar in a Bukkit Plugins project, numbered `X.Y.Z`, and both mods as files of one Mods project, “X.Y.Z for Fabric” and “X.Y.Z for NeoForge”. A Paper-only project has the plugin project alone.
- **Moonlands** runs the Paper jar only.

WorldAPI has `core`, `paper`, `modcore`, `fabric`, and `neoforge` since 3.4.0, and ships the mods since 4.2.0 (`worldapi.mods=true` in `gradle.properties`): the Paper jar is `worldapi-paper-X.Y.Z.jar` (the release attaches `worldapi.jar` too, for old links), Modrinth's versions `X.Y.Z+paper`, `+fabric`, and `+neoforge` (all through `scripts/modrinth_mods.py`: Paper's on the server only, the mods on the client or the server), and Moonlands' `jars.txt` names `worldapi-paper-X.Y.Z.jar`.

## Tasks

Tasks, milestones, and the owner's decisions live in Backlog.md, in `backlog/`, committed with the code: a task's record changes in the same commit as its work. Before you take, plan, or close a task, run `backlog instructions overview`, and change records only through the `backlog` CLI. A worktree under `.claude/worktrees/` finds the folder on its own. Anywhere else, set `BACKLOG_CWD` to the main checkout. Tasks are written in Russian. `doc-1` is the prompt that starts a session on a task. Epics pair across the family: the epic “Файлы и администрирование сервера для ИИ-агентов” here goes with the one of the same name in minecraft-mcp, which builds on these endpoints.

## Commits

Short one-line imperative English messages, one logical change per commit: “Send active effects and freezing with player.health”.

<!-- BACKLOG.MD GUIDELINES START -->
<!-- backlog.md-instructions-version: 2.0.0 -->
<h2>Backlog.md</h2>
<p>This project uses Backlog.md for tasks (plans, acceptance criteria, Q&amp;A), drafts, milestones, docs and project decisions.</p>
<ul>
<li><code>backlog agent-instructions</code> — Start here for Backlog work.</li>
<li><code>backlog &lt;command&gt; --help</code> — Commands and options (record changes via CLI only).</li>
</ul>
<!-- BACKLOG.MD GUIDELINES END -->
