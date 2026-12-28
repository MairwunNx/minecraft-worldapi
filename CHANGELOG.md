# Changelog

## 4.10.0

- 🎮 **Runs on Minecraft 26.4.1.** The plugin needs Paper 26.4.1 (its builds are still beta), the Fabric mod Fabric API 0.170.1 for 26.4.1, and the NeoForge mod NeoForge 26.4.1.7-beta or newer, on Java 25 as before. Servers still on 26.3 keep 4.9.1. `/worldapi` on the mods answers the same operators, LuckPerms' `worldapi.admin`, and singleplayer owners as before, and `/server/commands` lists and runs the mods' commands as it did.
- ⬆️ **Updated libraries.** The Paper API build 278 and NeoForm 26.3-2 for the mods, and the admin panel's packages, jsdiff 10 and the Inter and JetBrains Mono fonts 6 among them. Nothing changes in how WorldAPI works.

## 4.9.1

- ⬆️ **Updated libraries.** Ktor 3.6.3 and Exposed 1.6.2 inside every jar, Fabric API 0.170.0 for the Fabric mod, and the admin panel's packages, Vite 8.4.5 and TypeScript 7.1 among them. Nothing changes in how WorldAPI works.

## 4.9.0

An AI agent, or you, can now run the server through WorldAPI alone: put a plugin on it from Modrinth or from your disk, run a shell command when you allow it, restart the server and wait until it's back, then see how the new run loaded. The admin panel does all of it in the browser, and world files open as text.

### Files

- 📤 **Upload files and fetch them.** `PUT /files/upload` takes a file's bytes, up to `limits.maxUploadBytes` (512 MiB), and `POST /files/fetch` has WorldAPI download one from an `http://` or `https://` address, like a plugin from Modrinth, with its `sha256` checked. `files.fetch.httpsOnly` in `config.yml` takes `https://` alone, and `files.fetch.privateAddresses` lets fetches reach your own network. Text goes through the same syntax check, backup, and diff as a write. A jar or an image is written beside its place and moved in at once, and replaces a file only with `overwrite`. With `extract`, a zip unpacks into a folder, every entry checked first: nothing lands outside the folder or where a write couldn't go, within `limits.maxExtractFiles` and `limits.maxExtractBytes`. A fetch refuses addresses on the server's machine or its private network, and redirects to them, unless you allow them. A jar needs `host:execute`, and the answer says it needs a restart. Behind nginx, raise `client_max_body_size`: the wiki's “Reverse proxy” shows how.
- 🧬 **NBT reads as SNBT.** `/files/read` turns `level.dat`, player files, `data/*.dat`, and `.nbt` structures into indented SNBT, the text the game's commands take, marked `"format": "snbt"`. `offset`, `limit`, `tail`, and `grep` work as on any text, so an agent finds a player's diamonds with `grep=diamond`. It reads only: replace an NBT file whole with `PUT /files/upload`.
- 🔒 **Player files need `players:private`.** A world's `players/` folder, and `playerdata`, `advancements`, and `stats` in older worlds, hold where players stand and what they carry. `/files` now reads, lists, searches, downloads, and changes them only with `players:private` on top of `files:read`, as the players' endpoints do, and zips of a world leave them out without it.

### The host and restarts

- 🐚 **Shell commands.** `POST /server/shell` runs a command on the host, in the server folder or a folder inside it: check the disk, unpack an archive, run the server's scripts. It answers with the exit code and the output, stdout and stderr together, up to 64 KiB with the middle cut, tokens blanked. A command runs for up to 10 minutes, then dies with everything it started, and two run at once at most. It needs `host:execute` and `shell.enabled: true` in `config.yml`, which is off and only someone on the host can turn on. A command sees the server's environment variables, passwords in Docker's `environment` included. Every command goes to the audit log in full, with its exit code and time. Singleplayer worlds don't run them.
- ⏳ **Wait out a restart.** `GET /server` now has `bootId`, new each time the server starts, `phase` (`starting`, `running`, or `stopping`), and `readyAt`. To wait for a restart, keep `bootId`, schedule the restart, and poll `/server`: it stops answering once the countdown ends, then answers with a new `bootId` that turns `running` when the server has loaded. `POST /server/restart` and `/server/stop` answer with the current `bootId`, and every `server.status` event carries `phase` and `bootId`, `stopping` included. While the server loads or stops, `/server` answers at once, with empty lists and zero counts, instead of waiting for the busy server thread.
- 🚦 **How the server loaded.** `GET /server/startup` says how long loading took, which plugins didn't enable, and how many warnings and errors each plugin or logger wrote while the server loaded, read from `logs/latest.log`, so it sees what broke before WorldAPI started. With `logs:read`, each source also shows its first five lines of each, tokens blanked. Chat never counts. `previous` holds the report of the run before, so after updating a plugin you see what changed. WorldAPI keeps only that one, in its own folder, which `/files` never reaches.

### The admin panel

- 🗃️ **The panel's files, as in a file manager.** The Files page finds files by name or by the text inside and opens a match at its line, shows subfolders several levels deep with a filter like `*.yml`, and acts on the entries you tick: download, rename, move, copy, or delete, asking before it deletes or replaces anything. **New** makes folders and files, uploads the files you pick or drop, unpacks zips, and downloads from a URL. Before saving, the editor has WorldAPI check the change: a config that doesn't parse shows its line, anything else shows the diff. After a save, a bar offers the command or the restart that applies it. A binary file offers its download, and NBT reads as SNBT.
- 💻 **The panel's shell and restarts.** The Console page has a Shell tab for accounts with `host:execute`: run a command in the server folder or a folder inside it, and see its output, exit code, and time, with this visit's commands a keystroke away. While `shell.enabled` is off, the tab says how to turn it on. After a restart's countdown, the panel follows the server until it runs again: stopping, unavailable, loading, running. Then it shows how the new run loaded: the time, the plugins that didn't enable, and warnings and errors by plugin. `GET /server/shell` tells whether shell commands run, for the panel and your own tools.

## 4.8.0

- 📁 **Every server file.** `/files` and the panel read any text file in the server folder: plugin data, scripts, `.env`, the worlds' text files. A binary file, such as a jar or `level.dat`, answers `binary_file` with its size instead of lines. Writing takes text in a file of any name. WorldAPI's own folder, its backups, and links out of the server folder stay closed, and `logs/` stays read-only.
- 🙈 **Hide what you want.** `files.hidden` in `config.yml` takes glob patterns, like `"*.db"` or `"plugins/LuckPerms/**"`, for files nobody may list, read, or write. `files:read` now reaches other plugins' passwords and API keys, so hide those, or give `files:read` only to people you trust with them.
- 🌳 **Folders as a tree.** `GET /files` opens subfolders up to five levels down with `depth`, keeps only the files you want with `pattern`, a glob like `*.yml` or `**/config.yml`, and pages through a long list with `limit` and `cursor`. A subfolder with thousands of files, like `world/region`, stays closed: it shows how many files and folders it holds, their size, and the most common extensions.
- 🧾 **See what a write changes.** `/files/write`, `/files/edit`, and `/files/set` answer with a unified diff of the change, three lines of context around each edit, cut at 8 KiB. Add `"dryRun": true` to check a write first: WorldAPI checks the permissions, the `sha256` you read, and the edits, then shows the diff and writes nothing, keeps no backup, and adds nothing to the audit log.
- 🎯 **Edits that miss say why.** When `oldText` isn’t in the file, `/files/edit` shows the closest lines, numbered, and names what differs: the indentation and by how many spaces, tabs, spaces at a line’s end, quotes, line breaks, or the text itself. When it appears more than once, the answer lists the lines it starts on. Line numbers copied along from `/files/read` no longer break an edit: WorldAPI leaves them out when the text is then unique, and says so.
- 🩺 **Broken configs stay off the disk.** Before a write, WorldAPI parses what a YAML, JSON, HOCON, or TOML file would hold, and the `\u` escapes of a `.properties` file. A result that doesn’t parse answers `invalid_syntax` with the line, the column, the parser’s message, and the lines around it, and writes nothing. `"force": true` writes it anyway, and a file broken before the change takes edits that don’t fix it yet, so it can be fixed step by step. Both answer with `warnings`.
- 🔎 **Search the server folder.** `GET /files/search` finds files by name, like `*.yml` or `plugins/*/config.yml`, or by the text inside, with line numbers that `/files/read` takes and context around each match. It reads every text file you may read, skips binaries and files over 8 MiB, and answers within a budget of files, bytes, and 10 seconds: when one runs out, you get what it found so far and a hint to narrow the search. `limits.searchFiles`, `limits.searchBytes`, and `limits.searchFileBytes` in `config.yml` set the budget.
- 🧱 **NeoForge answers its errors.** On NeoForge, every error, like a missing file, a refused write, or an unknown path, answered 500 instead of its own code and message. It now answers as on Paper and Fabric.
- 🧩 **NeoForge's configs.** `GET /server/configs` lists `config/neoforge-synced.toml` and `config/neoforge-local.toml`, the files NeoForge 26.3 writes, in place of names it no longer uses.
- 🔁 **How a change takes effect.** Every write answers with `apply`: `none`, a console `command`, or a `restart`, with the reason. `server.properties` and Paper's configs need a restart, a world's data packs `minecraft:reload`, and `ops.json` and the other lists nothing. A file in a plugin's folder, or a mod's config, needs its reload command, like `plan reload` or `chunky reload`, when the server knows one. On NeoForge, a config NeoForge watches needs nothing: it reads the file again by itself. WorldAPI runs nothing: you or your agent decide.
- 🗂️ **Move, rename, copy, and delete.** `POST /files/operations` runs up to 50 operations in order: `move` (a rename too), `copy`, `delete`, and `mkdir`, which makes every folder on the way. The first failure stops the rest, and the answer says what ran, what failed and why, and what didn't run. A deleted or replaced text file goes to the backups first. Folders and binaries go for good, and the answer says so. A copy takes a whole folder, up to `limits.maxCopyBytes` (1 GiB). The server folder, a loaded world, its `session.lock`, and `plugins/`, `mods/`, `config/`, and `libraries/` as a whole stay put while the server runs. Each operation leaves its own line in the audit log.
- 📦 **Download files and folders.** `GET /files/download` sends one file byte for byte, with its SHA-256 in `X-SHA256`, or a folder or several paths as a zip that Windows, macOS, and Linux open without extra programs. The zip keeps paths and modification times, takes only what you may read, and `name` picks files by a glob. Over `limits.maxDownloadBytes` (2 GiB), it answers `too_large` with the size before sending anything. Save the world with `POST /server/save` before you download it.
- 📂 **Writes make their folders.** `/files/write` takes `"createFolders": true` to make the folders on the way to a new file, instead of answering `folder_not_found`.
- 🔐 **`host:execute`.** A new permission for code on the host: writing, moving, copying, or deleting a jar, a class, or a `.sh`, `.bat`, `.cmd`, `.ps1`, `.exe`, `.so`, `.dll`, or `.dylib` file needs it on top of `files:write`. Only `owner` has it. A `config.yml` whose `owner` group lists what an earlier release shipped gets it on its own, while a changed `owner` needs `"host:execute"` added by hand.
- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 277 and Fabric API 0.169.4, with tomlj 2.2.0 to check TOML configs, the SQLite driver 3.55.0.0 in the mods, and the admin panel's newest packages.

## 4.7.3

A security round: revoking a token or ending a panel session now stops its live stream too, vanished players stay hidden everywhere, and a few paths around files, the panel, and Java scripts close.

- 🔌 **Revoking reaches the WebSocket.** A revoked or expired token, a deleted panel account, a sign-out, or a password change closes the connections that used it within a heartbeat, and narrowed permissions drop the topics no longer allowed. Before, an open socket kept streaming until the server restarted.
- 🫥 **Vanished means vanished.** A vanished player's statistics and advancements read as offline, world player counts and the `sleeping` count leave them out, a death by a vanished killer is hidden like their other events, and boss kills and raid wins don't name them, for every client without `players:moderate`.
- 📍 **Plugins' places stay hidden.** A plugin that answers with a place itself, or inside an optional or a plain object, no longer shows coordinates to visitors, and an event whose whole payload is a place is refused at registration.
- 📁 **Files.** Anything under `logs/` needs `logs:read` however the path is spelled, like `./logs`, and writing `ops.json` or `permissions.yml` needs `server:console` in any letter case.
- 🔑 **Tokens.** Revoking a token takes the permissions it has, as deleting an account does, so an admin can't revoke the owner's tokens. A new `config.yml`, which holds the first token, is readable only by its owner.
- 🌐 **Browsers.** The panel's session counts only from the panel's own origin, port included, so a page on another port of the same host can't use it. A singleplayer world refuses `Origin: null`, which sandboxed frames send.
- ☕ **Java scripts.** The default `scripts.blockedApis` also blocks the network, the method handles that define classes or call members by name, and the file constructors that take a path as text. Servers that already have a `config.yml` keep their list: copy the new one from the default to pick it up.
- 📝 **The audit log** keeps the text of a console command WorldAPI refused for naming a `worldapi.*` node.
- 🧹 **Singleplayer.** The file that tells local clients where the world is goes away when the game exits, and files a killed game left behind go at the next start.

## 4.7.2

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 273, Fabric API 0.169.0, and NeoForge 26.3.0.119, with Kotlin 2.5.0, ECJ 3.47.0 for Java scripts, and the admin panel's newest packages.

## 4.7.1

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 271, Fabric API 0.167.0, and NeoForge 26.3.0.118, with Ktor 3.6.2, the PostgreSQL driver 42.7.15, and the admin panel's newest packages.

## 4.7.0

- 🤫 **Private messages in the history.** With `events.whispers: true` in `config.yml`, WorldAPI records what players send with `/msg`, `/tell`, `/w`, and `/r`, and the same commands of Essentials and other chat plugins, as `player.whisper`: the sender, the recipient, and the words. Tokens and panel accounts with `logs:read` read them, since they saw these commands already. Visitors never do. `events.whisperCommands` and `events.replyCommands` list the commands. It's off by default.
- 📍 **Local chat.** On Paper, a chat line that a chat plugin kept to the players nearby, or to a channel, says `channel: local` and names in `heard` who got it. Every other line says `channel: public`.
- 🔎 **Several words at once.** `GET /events` takes `words`, separated by commas, and finds events with any of them, or with every one with `match=all`. Case, accents, ё, and colors don't matter, and only the values count, never the keys: `text=message` no longer finds every chat line.
- 👥 **A player's conversations.** `GET /events?involving=Alex` finds Alex's events and the private messages sent to Alex, so a talk between two players reads in one list.
- 💬 **The panel's chat shows private and local messages.** Accounts with `logs:read` see private messages beside the chat, marked and with their recipient, and local lines say who heard them. A player field narrows the history to their lines and the messages sent to them, and a channel picker to public, local, or private chat.
- 🔒 **A webhook with `*` leaves private messages out.** It posts them only when it names `player.whisper`.

## 4.6.2

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 259 and NeoForge 26.3.0.115, with the admin panel's newest packages.

## 4.6.1

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 253, Fabric API 0.166.2, and NeoForge 26.3.0.103, with kotlinx.serialization 1.13.0 and the admin panel's newest packages.

## 4.6.0

- ✍️ **Plugins take requests, not only questions.** A plugin on expansion API 2.1 can offer actions: `POST` or `DELETE /extensions/<namespace>/<path>`, like spawning one of its bosses or putting a player into AFK. Each action needs the permission the plugin names, never answers a visitor without a token, and lands in the audit log. `GET /extensions` lists every action with its permission and the body it reads, and the MCP server calls them with `call_extension`.
- 🧵 **The mods start beside Allay and Mo’Bosses.** On Fabric, WorldAPI's first start could read another mod's `config.yml` as its own and stay off. It now reads its defaults from a path of its own.

## 4.5.0

- 🧩 **Expansion API 2.** Plugins and mods share their data through `com.mairwunnx:worldapi-expansion` 2.0.0: an expansion declares its parameters, resources, and events as fields, and its events carry typed data. Plugins built against API 1 keep working.
- 📋 **What a plugin's data looks like.** `GET /extensions` lists the parameters each resource reads and the shape of its answers and events, for plugins on API 2, so clients and AI agents know what to ask for.
- 🔒 **Coordinates and vanished players in plugins' data.** WorldAPI leaves places out of a plugin's answers and events for clients that mustn't see coordinates, and hides a plugin's event while any player it names is vanished.

## 4.4.0

- 📊 **bStats on Paper.** The Paper plugin reports to bStats which database WorldAPI keeps its history in, and how many REST requests and WebSocket connections it served. `metrics: false` in `config.yml` turns it off; the Fabric and NeoForge mods send nothing.

## 4.3.3

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 245 and Fabric API 0.165.2, with Exposed 1.6.1 and the admin panel's newest packages, i18next 27 among them.

## 4.3.2

- ⬆️ **Updated libraries.** WorldAPI builds on Paper 26.3 build 237 and NeoForge 26.3.0.101, with Ktor 3.6.1, the SQLite driver 3.54.1.0 in the mods, and the admin panel's newest packages.

## 4.3.1

- 🔊 **One click for every button.** Each button in `/worldapi` and the token menu that does something clicks for the player who pressed it, “Cancel” now included, with the same sound as Mo’Bosses’ menus. Glass panes and buttons that can’t act yet, such as “Create token” before you pick a group, stay silent.

## 4.3.0

WorldAPI tells your Discord, Telegram, or Slack what happens on the server, and an AI agent connects in one click. Webhooks and MCP connections are made in game, in the admin panel, or through the API, and anything made through the API to the world can be undone.

### Webhooks

- 📣 **Events to chat services.** Discord, Slack (Mattermost and Rocket.Chat too), Telegram, Microsoft Teams, Google Chat, or any URL as JSON signed with HMAC-SHA256. Chat services get a short message in English, Russian, Spanish, Portuguese, or German; you can reword any message with placeholders such as `{player}`.
- 🎛️ **The events you want.** Ready sets (everything notable, players, the server, chat), single events, `player.*` for a prefix, or `*` for everything notable. Pause, test, edit, or delete a webhook at any time.
- 🎮 **From the game.** An operator runs `/worldapi webhook` and clicks through: the service, the events, the language. Then a window asks for the webhook URL or the Telegram bot token, which goes straight to WorldAPI, never into chat, a command, or the log. WorldAPI finds the Telegram chat by itself.
- 🖥️ **In the panel and the API.** Access → Webhooks in the admin panel; `/webhooks` in the API with the new `webhooks:manage` permission, which the default `admin` and `owner` groups have. Webhooks in `config.yml` (`webhooks.hooks`) keep working, and `webhooks.enabled: false` turns every webhook off.
- 🔒 **Safe by default.** A webhook never gets a permission its maker lacks, and by default sees no coordinates and no chat. One made in game, in the panel, or through the API posts over HTTPS only, and never to the server's own machine or private network, unless `webhooks.allowPrivateAddresses` allows it. Messages can't ping `@everyone` or carry links from game text, and a test message goes out once per webhook every 10 seconds.

### MCP connections

- 🤖 **One click to an AI agent.** A token of the new kind “MCP” comes with a ready setup for Claude Code, Codex, Cursor, OpenCode, or any MCP client: a command to paste or a file to save. In game, `/worldapi mcp <name> [group]` gives a copy button per client; in the panel, Tokens → New token → AI agent (MCP).
- 📁 **For one project only.** A switch sets the agent up for every project on your machine or for the one you're in, with a reminder to keep the token's file out of git.
- 🌐 **`http.publicUrl`** names the address people reach the API at, for the setup to point there.

### The world

- ↩️ **Undo.** Setting and filling blocks and editing containers through the API keeps what they replaced, until the server stops: `GET /changes` lists the changes and `POST /changes/{id}/undo` puts the blocks back, a chest's items included. It doesn't touch blocks players changed since unless you ask, and players' own actions aren't recorded. `limits.undoBlocks` caps the memory it takes.
- 🧱 **A whole area at once.** `GET /worlds/{world}/blocks?from=x,y,z&to=x,y,z` reads every block in a box, up to `limits.maxReadBlocks`, and with `spawns=true` shows where monsters could spawn.
- 📚 **The game's ids.** `GET /registries` lists items, blocks, entities, effects, enchantments, biomes, structures, sounds, and more, mods' included, with search by words.
- 🧑‍🌾 **Villagers' homes.** A villager shows the bed and the workstation it claimed.
- 🔎 **Search the history.** `GET /events?text=` finds events by their text, chat included, in any language. It needs `players:private`.

### What to do when you update

- `admin` and `owner` in an older `config.yml` get `webhooks:manage` without an edit, as long as they list what 4.2 shipped. If you changed either group, add `"webhooks:manage"` to it yourself.

## 4.2.1

Updated libraries; nothing changes in the API.

- 📦 **Updates.** Built against Paper 26.3 build 223 and NeoForge 26.3.0.99. Updated the MariaDB and MySQL driver to 4.0.0, kotlinx-serialization, and the admin panel’s libraries.
- 🔐 **MySQL and MariaDB connect as before.** The new driver turns on TLS with certificate checks by default, which most database servers on the same machine would fail. WorldAPI keeps connecting without TLS, as it did; to turn TLS on, set `sslMode` (`verify-full`, `verify-ca`, or `trust`) under `database.properties` in `config.yml`.

## 4.2.0

WorldAPI runs on Fabric and NeoForge now, on a dedicated server and in the world you play alone. Everything Paper serves, the mods serve the same way, so sites, minecraft-mcp, minecraft-exporter, and the dashboard work with them unchanged. On Paper nothing changes but the jar's name.

### Fabric and NeoForge

- 🧩 **Three jars.** `worldapi-paper`, `worldapi-fabric` (needs Fabric API), and `worldapi-neoforge`, for Minecraft 26.3 on Java 25. On Modrinth each is its own version, `4.2.0+paper`, `+fabric`, and `+neoforge`; Hangar keeps the Paper one. `worldapi.jar` on GitHub stays the Paper jar, so old links keep working.
- 🖥️ **A dedicated mod server** works as Paper does: the same REST API and WebSocket, config, tokens, permissions, admin panel, and `/worldapi`. `/server/plugins` lists the mods. Permissions in game come from fabric-permissions-api (LuckPerms, for one) or NeoForge's PermissionAPI, else operator level 2.
- 🌍 **Worlds by dimension.** On the mods the worlds are `overworld`, `the_nether`, `the_end`, and a mod's own as `namespace:path`. Every platform also takes the other's names, so `world_nether` finds the Nether on Fabric, and `the_nether` on Paper.
- 🔌 **Expansions in mods.** A Fabric or NeoForge mod shares its data through the same expansion library as a plugin: WorldAPI finds it through `META-INF/services`.
- 📜 **Java scripts stay on Paper.** On the mods `/scripts` answers 501 `not_supported`.

### Singleplayer

- 🎮 **Your world on HTTP.** Put the mod in your game, open a world, and WorldAPI listens on `127.0.0.1:8110` for as long as it's open, then frees the port when you leave. A second game takes the next port.
- 💾 **Each world its own data.** History, sessions, and issued tokens live in the save's `worldapi/` folder, and move, copy, and go with it. The config and its token in `config/worldapi/` serve every world.
- 🤖 **minecraft-mcp finds the game by itself.** While a world is open, WorldAPI writes its address and token to `~/.worldapi/local/`, readable by you only. `/worldapi connect` copies the token and the line that adds minecraft-mcp to Claude Code.
- 🛡️ **Only this computer.** A singleplayer world never listens beyond `127.0.0.1`, and refuses requests whose `Host` or a browser's `Origin` points elsewhere, so a web page can't reach it through DNS rebinding. LAN guests play as usual and don't reach the API.

### Everywhere

- 🧭 **Where it runs.** `GET /server` adds `platform` (`paper`, `fabric`, `neoforge`), `side` (`dedicated`, or `integrated` under a singleplayer world), `lan`, `cheats`, and `paused`.
- 👀 **What a player looks at.** `GET /players/{player}?include=target` adds the block and the entity in their line of sight within 64 blocks, and where their eyes are. Needs `players:private`.
- 🔒 **The same guard on Paper.** A Paper server that listens on a loopback address checks `Host` and `Origin` the same way.

## 4.1.1

A security release that takes something away from moderators: making operators now needs `server:console`.

### Security

- 🔒 **Moderators could reach every permission.** `players:moderate`, which the default `moderator` group has, could make any player an operator. An operator may run `/worldapi`, which makes tokens and panel codes with any permission, `code` and `files:write` among them. Making or unmaking operators now needs `server:console`, which only `admin` and `owner` have by default: `PATCH /server/ops`, `PATCH /players/{player}/permissions`, and writing `ops.json` through `/files`.
- 🔒 **WorldAPI's own permissions stay out of the API.** `POST /server/commands` refuses any command that names a `worldapi.*` node, such as `lp user Steve permission set worldapi.admin true`, with 403 `protected_permission`, whatever the token holds. Change those permissions in game or in your permissions plugin.

### What changes for moderators

- A `moderator` token or account can no longer make or unmake operators; it gets 403 `missing_scope`. Kicks, bans, the whitelist, and reading the operator list stay as they were. Give `server:console` on purpose to anyone who should make operators, knowing it reaches as far as `owner`.
- The panel shows the operator button on a player's page only to accounts with `server:console`.

## 4.1.0

- ⌨️ **The server's commands.** `GET /server/commands` lists every command the server has, once each: the game's, the server's, and every plugin's, Brigadier ones included, with its aliases, the plugin that owns it, its description, and its usage, such as `/give <targets> <item> [<count>]`. `query` searches names, aliases, and descriptions, several searches at once; `plugin` lists one plugin's. WorldAPI builds the list once and builds it again when a plugin is enabled or disabled. The MCP server's `search_commands` reads it.
- 🔑 **A permission for it.** `commands:read` reads the catalog without running anything; `server:console` reads it too. The default `moderator`, `admin`, and `owner` groups have it; `viewer` and anonymous visitors don't. If your `config.yml` lists its own groups, add `commands:read` where you want it.
- 🖥️ **The panel knows the commands.** The console's command line suggests commands as you type and shows the usage of the one you picked. The plugins page shows what each plugin shares through the expansion API and how many commands it has.

## 4.0.1

A security release. Update soon if anyone but you holds a token or a panel account.

### Security

- 🔒 **A token or account without permissions got every permission.** A token with an empty list, an issued token whose group you later removed from `config.yml`, or a panel account with such a group passed every permission check, `code` and `files:write` among them. Anyone with `tokens:manage` could make such a token. Now it gets nothing, and `POST /tokens` asks for at least one group or permission.
- 🔒 **A token named `anonymous` counted as an anonymous visitor**, with a visitor's view and rate limit. A token is now always a token, whatever its name.
- 🔒 **The docs page pins its script.** `/docs` loaded the newest Scalar from a CDN on the panel's own origin, so a bad release there could have acted with a signed-in admin's session. It now loads one version, checked against its hash, under a Content-Security-Policy.
- 🔒 **WebSocket clients have a message limit.** One connection could send subscriptions without end, each building a snapshot on the server thread, or try one token after another. A connection now sends up to 30 messages at once and 120 a minute; past that it gets `rate_limited`.
- 🔒 **Anonymous clients lose coordinates at any depth.** Location keys inside an object or a list of an event, as a plugin's event may carry them, are stripped too, not only those at the top.
- 🔒 **A grep can't hang a thread.** `GET /files/read` with `regex=true` stops after 5 seconds with 400 `grep_timeout`, so a pattern that backtracks forever can't keep a thread busy.
- 🔒 **Smaller things.** Sign-in bodies are read up to 4 KiB, not in full first. A failed sign-in keeps the name in the audit log only when it could be an account name, since anyone on the internet types it and AI agents read that log. `X-Forwarded-Prefix` counts only as a plain path for the OpenAPI document, which keeps a few copies at most. Anonymous clients no longer see a plugin's error message, only that it failed. The list of item keys without an icon stays bounded. `config.yml` refuses a token that is still a `${VARIABLE}` placeholder. The panel's sign-in sends you back only to a page on its own site.

## 4.0.0

WorldAPI 4.0 keeps one way for other plugins to share their data: the expansion API. Nothing changes for clients, sites, or the MCP server; only plugins that still use the older bridge need an update.

- 💥 **Breaking: the bridge is gone.** The `java.util.function.Function` WorldAPI put in Bukkit's `ServicesManager` for other plugins, with requests as maps, no longer exists. A plugin that still registers through it finds nothing and shares nothing, without an error. Plugins share through the [expansion API](https://github.com/MairwunNx/minecraft-worldapi/wiki/Expansions), `com.mairwunnx:worldapi-expansion` on Maven Central since 3.4.0, under the same namespaces, paths, and topics. Mo’Bosses moved in 2.9.0, so update it to 2.9.0 or newer before WorldAPI, or its data drops out of `/extensions/mobosses` until you do.

## 3.4.0

- 🧩 **An expansion API for other plugins.** `com.mairwunnx:worldapi-expansion` on Maven Central is a small Java library without dependencies: a plugin lists its resources and event types, WorldAPI serves them at `/extensions/<id>/…` and as `ext.<id>.*` topics, and the plugin publishes its events with one call. Register it from code, or name it in `META-INF/services` and WorldAPI finds it by itself. A resource learns who asks and whether they may see coordinates, so a public resource can leave them out for visitors. The bridge through Bukkit's services keeps working as before. The wiki's [Expansions](https://github.com/MairwunNx/minecraft-worldapi/wiki/Expansions) shows a plugin from start to end.
- 🏗️ **Ready for more platforms.** The code now sits in modules: `core` without Bukkit, `paper` for the plugin, and frames for Fabric and NeoForge mods, which don't do anything yet and aren't published. The plugin, its endpoints, its config, and its jar's name stay the same.

## 3.3.0

- 📍 **The spawn point.** `GET /spawn` shows where players join for the first time and respawn without a bed: the world, the point, which way they face, the respawn radius, and spawn protection. `PATCH /spawn` moves it, to another world too, and changes the radius. A world's page in the panel shows it and, with `world:write`, moves it.
- 🐛 **Spawn pitch.** Moving a world's spawn with `PATCH /worlds/{world}` no longer resets where players look up or down.
- 📖 **A manual on the wiki.** The docs moved to the [GitHub wiki](https://github.com/MairwunNx/minecraft-worldapi/wiki), step by step. The HTTP exposure warning in the console links to its “Reverse proxy” page.

## 3.2.0

- 🧊 **Blocks look like blocks.** Item icons draw block items as the game’s inventory does: an isometric cube with the top lit and the sides shaded, slabs half as tall, grass and leaves in their plains colors, and chests, ender chests, and barrels with their lids and latches. Other items stay flat, as in the game. Block icons are 64×64.
- 🔑 **A forgotten password has a second way back.** `POST /accounts/{name}/reset` gives an admin with `tokens:manage` a code that sets a new password for someone who can’t get into the game; the panel shows it next to each account. `/worldapi admin` in game still works too.
- 💬 **The panel writes to chat** as the server, from the Chat page.
- In the panel, worlds in the overview link to their pages, stack counts are white with a shadow, as in the game, and icons that weren’t ready yet appear without a reload.

## 3.1.0

- 🧰 **A menu in game.** `/worldapi` alone opens a chest menu: WorldAPI’s state, a code for the admin panel, tokens to see, create (type the name in chat), and revoke, panel accounts, groups, and a config reload. The subcommands stay.
- 🔗 **A link to the panel.** With the new `panel.publicUrl` in `config.yml`, `/worldapi admin` sends a clickable link that opens the panel with the code already filled in.
- 🖥️ **The panel grows.**
  - A Worlds section edits time, weather, difficulty, game rules, and the border, and shows entities, the busiest chunks, a locate box, and containers near a point.
  - Inventories, ender chests, and chests show real item icons, and their slots take part of a stack, put an item in, or clear.
  - Enchantments read as in the game’s tooltip, one per line with Roman numerals and curses in red.
  - A player’s page lists every advancement by tab, and every death a page at a time.
  - The file editor highlights YAML, JSON, .properties, TOML, and logs.
  - A link with `?code=` opens the sign-in with the code filled in.
- 🖼️ **Item icons** for the panel at `GET /icons/{key}`. Mojang’s textures can’t ship in the jar, so WorldAPI downloads the game’s client for the server’s version from Mojang once, into `plugins/WorldAPI/cache`, and reads icons from it. `panel.icons: false` turns this off.
- ✂️ **Take part of a stack.** `POST …/slots/{slot}/take` with an `amount` takes items from a player’s inventory, ender chest, or a container, and leaves the rest with its enchantments and name.
- 📝 **ops.json, whitelist.json, and the ban lists are writable** through `/files`. WorldAPI applies the new content through the server, which saves the file itself, so nothing it keeps in memory gets lost. Every file says why when it stays read-only (`readOnlyReason`).
- `POST /server/commands` runs commands as the console, so `say` reads “[Server] …” in game instead of “[FeedbackForwardingSender] …”. The output is what the command printed to the console.

## 3.0.0

WorldAPI 3.0 gives server owners an admin panel, configs and logs as files, and finer permissions. Read “Upgrading from 2.x” below before you update: the API changed in places.

- 🖥️ **An admin panel** at `/admin`, served by WorldAPI itself: live load, JVM and host numbers, the console streaming live with a command line, chat, players with their inventories and deaths, files with an editor, plugins, tokens, accounts, and the audit log. Run `/worldapi admin` in game for a code, then sign in with a password. Each account sees what its groups allow.
- 🔑 **Permissions and groups replace scopes.** Sixteen permissions, from `server:read` to `files:write`, and four groups in `config.yml` (`viewer`, `moderator`, `admin`, `owner`) that you can change or extend. Tokens and accounts list either. Nobody hands out a permission they lack. The in-game token menu offers groups.
- 🗂️ **Configs and logs as files.** `GET /files` lists a folder, and `GET /files/read` reads numbered lines a page at a time, the last lines, or by search with context, gzipped logs included. `POST /files/edit` replaces exact text, `POST /files/set` sets keys in YAML (comments kept), `.properties`, or JSON, and `PUT /files/write` replaces a file. Writing needs `files:write`, which only `owner` has. Every write keeps the previous version and checks the file didn’t change meanwhile. `GET /server/configs` lists the server’s and each plugin’s configs.
- 🧍 **A player in one request.** `GET /players/{player}?include=inventory,enderchest,effects,deaths,sessions,statistics,advancements`. Inventories and ender chests of offline players now read from their playerdata. `deaths` gives the last death place and the newest five deaths with causes and killers.
- 📦 **Containers.** `GET /worlds/{world}/containers` finds chests, barrels, shulker boxes, and the like near a point, with how many of an item each holds. New endpoints put items into a container’s slots, empty them, or add to a container.
- 🧭 **One search for everything.** `GET /worlds/{world}/locate?kind=block|biome|structure` finds the nearest blocks, biomes, or structures, several targets at once.
- 🐄 **Entities without a flood.** `GET /worlds/{world}/entities/summary` counts entities by type and names the busiest chunks with their hoppers. Entity lists page 25 at a time and filter by name and chunk. An entity shows a villager’s trades, a dropped item’s stack, its lead, and why it spawned.
- 📈 **Deeper numbers.** `GET /server/performance` adds the JVM: memory pools, garbage collection, threads, classes, buffers. `GET /server/system` describes the host: load, memory, swap, disk, container limits, open files. `GET /server` lists the datapacks, and `GET /server/plugins` each plugin’s config files.
- 🖨️ **The console live,** on the `server.console` topic, with tokens blanked as in `GET /server/logs`.
- ⏹️ **`POST /server/stop`**, with a countdown like restart.
- 🚨 **A warning when WorldAPI is reachable without HTTPS.** When a request comes from the internet straight to the port, or through a proxy that serves plain HTTP, the console shows a framed warning (at most every 6 hours) and the admin panel a red banner before anyone types a password. Requests from the machine itself and local networks don’t count.
- `limit=0` on a paged list answers with the total alone.
- `GET /players/{player}/inventory` and `/enderchest` read offline players from their playerdata too.
- The OpenAPI document names each operation’s permission in `x-scope`, the alternatives in `x-scopes-any`, and in `x-also-needs` the one that coordinates and items need on top, so clients can tell what a token may call.
- `invulnerable` in entity and player data shows the flag that `PATCH` sets again. Since Paper 26.3 build 205 the old check answers whether damage gets through, which is also true for a player in creative mode.
- Exposed 1.6.0 inside the jar. Built against Paper API 26.3 build 205 with Gradle 9.8.1.

### Upgrading from 2.x

- **Tokens keep working.** `read` now means the `viewer` group, `write:world` and `write:players` mean `world:write` and `players:write`, and `admin` is the `admin` group: everything but `files:write` and `code`. The log names tokens that still use the old names. Add `groups` to `auth` in your `config.yml` only if you want to change them; the defaults apply without it.
- **The `admin` scope no longer covers `code`, and neither does the `admin` group.** Give `code` or the `owner` group to whoever runs Java scripts.
- **Removed:** `GET /worlds/{world}/structures/nearest` and `GET /worlds/{world}/search`. Use `GET /worlds/{world}/locate`; its results come in `found`, each with `type`, `x`, `y`, `z`, and `distance`.
- **Entity lists** return 25 entities per page unless you pass `limit`.
- **The `hello` message on the WebSocket** lists permissions such as `server:read` instead of scopes.
- **Vanished players** show to clients with `players:moderate` rather than `admin`; the `admin` group has it.
- The database gets two tables, `accounts` and `admin_sessions`, on the first start. Nothing else changes in it.

## 2.4.0

- 🐺 **A leaderboard of tamed animals,** `GET /leaderboards/tamed`. The game keeps no such statistic, so WorldAPI counts the pets already in the world once, by their owners, from the loaded mobs and the entity files of every world, and adds every taming after that. A pet that died before that first count left no trace. The database gets two small tables on the first start.

No field was renamed or removed.

## 2.3.0

- 🔌 **Other plugins share their data through WorldAPI.** A plugin registers a namespace through a bridge in Bukkit’s services, with nothing of WorldAPI’s on its classpath: resources WorldAPI reads from it on request, at `GET /extensions/{namespace}/{path}`, and events it publishes, as `ext.<namespace>.<event>` topics on the WebSocket and, when it asks, in the event history. The plugin keeps its data; WorldAPI stores none of it. Anonymous clients see only what the plugin marks public, and the new `extensions.private` setting closes any of it. `GET /extensions` lists what a client may read. The reference describes the contract for plugin authors.
- The default `auth.anonymous.endpoints` adds `/extensions` and `/extensions/**`; add them to your own `config.yml` to let visitors read public plugin data.

No field was renamed or removed.

## 2.2.0

- 📊 **A section in Plan.** With [Plan](https://modrinth.com/plugin/plan) installed, its server page shows WorldAPI's version, endpoints, WebSocket clients connected now, active tokens, and events in history. Each player's page lists the tokens they made in game, with scopes and expiry, and the players table counts them. Token values never reach Plan. Plan is optional; WorldAPI runs the same without it.
- 👻 **Vanished players stay hidden.** While a vanish plugin (SuperVanish, PremiumVanish, Essentials, and others) hides a player, every client without the `admin` scope sees them as offline: not in `GET /players/online` or the online counts, `online: false` without a position in player lists and profiles, missing from entity lists, and `409 player_offline` where a player must be online. Live events and snapshots about them reach `admin` clients only, and so do the events and play sessions recorded while they were hidden. Counts inside events leave them out for everyone. The database gets a `hidden` column in `events` and `sessions` on the first start; existing rows stay visible.

## 2.1.0

- **Items tell what they are.** Wherever WorldAPI shows an item, it now adds the enchantments stored in an enchanted book, the item’s attributes (a sword’s attack damage and speed, armor points and toughness, custom modifiers), the effects of potions, tipped arrows, and suspicious stew, armor trims, dye colors, the anvil repair cost, a written book’s title and author, firework flight and explosions, and what’s inside shulker boxes and bundles. Fields an item doesn’t have are left out, so payloads stay small.
- A player’s worn and held items in `GET /worlds/{world}/entities/{uuid}` now follow `privacy.anonymous.inventories`, like the rest of their inventory.

No field was renamed or removed.

## 2.0.0

WorldAPI goes public: MIT-licensed, on Modrinth and Hangar, with releases made by hand from GitHub Actions.

- **Pick your database.** SQLite stays the default and needs no setup. PostgreSQL, MySQL, and MariaDB work too: set the new `database` section in `config.yml`. An existing `worldapi.db` keeps working with no data lost.
- **Find things nearby** with `GET /worlds/{world}/search`: the nearest blocks of some types in loaded chunks, or the nearest biome. Block search always needs a token, since it would work as an x-ray.
- **Recipes** with `GET /recipes`: what makes an item, and what uses it.
- **The console log** with `GET /server/logs`, for admin tokens, with tokens blanked out.
- **Restart with a countdown** with `POST /server/restart`: it warns players in chat, saves, and stops the server; `DELETE` calls it off. Something must start the server again, such as Docker’s restart policy.
- **Clear entities in bulk** with `DELETE /worlds/{world}/entities`: by type and area, sparing players, named mobs, and pets, with a dry run.
- **Find lag faster**: `GET /worlds/{world}/chunks?sort=entities` puts the busiest chunks first, and `GET /server/performance` names each world’s most common entity types.
- A world’s time now says how many ticks are left until night and whether beds work.
- Advancements name their parent, so the list of unfinished ones reads as what to do next.
- New `limits`: `maxBlockSearchRadius`, `maxBiomeSearchRadius`, `maxEntityRemoval`, `consoleLines`. Older configs load as they are.

No field was renamed or removed, so 1.x clients keep working.

## 1.1.1

- Each player’s experience total starts from the `XpTotal` the game already keeps, instead of from zero.

## 1.1.0

- `GET /server` carries TPS, tick time, heap, loaded chunks, and entities.
- New leaderboards: netherite mined, and experience gained, which WorldAPI counts itself.

## 1.0.2

- `player.health` carries active effects and freezing.

## 1.0.1

- Tokens made in game with a scope menu, listed and revoked with `/worldapi token`.
- Port 8110 by default, clear of BlueMap’s 8100.
- Request bodies are capped, WebSockets are limited per client, and only known proxies may set `X-Forwarded-For`.
- Online players’ playtime reads under its vanilla id, so they stay on the boards.

## 1.0.0

- The first release: REST and WebSocket access to the server, worlds, blocks, entities, players, inventories, statistics, leaderboards, and events; tokens with scopes; an OpenAPI document; Java scripts, off by default.
