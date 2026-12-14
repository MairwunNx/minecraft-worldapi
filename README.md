# WorldAPI

![WorldAPI: your Minecraft server on HTTP](https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/hero.webp)

<p align="center">
  <a href="https://modrinth.com/plugin/worldapi"><img alt="Modrinth" src="https://img.shields.io/modrinth/dt/worldapi?logo=modrinth&label=Modrinth&color=00AF5C"></a>
  <a href="https://hangar.papermc.io/MairwunNx/WorldAPI"><img alt="Hangar" src="https://img.shields.io/hangar/dt/WorldAPI?label=Hangar&color=1E88E5"></a>
  <a href="https://www.curseforge.com/projects/1766131"><img alt="CurseForge for Paper" src="https://img.shields.io/curseforge/dt/1766131?logo=curseforge&label=CurseForge%20for%20Paper&color=F16436"></a>
  <a href="https://www.curseforge.com/projects/1766173"><img alt="CurseForge for Fabric &amp; NeoForge" src="https://img.shields.io/curseforge/dt/1766173?logo=curseforge&label=CurseForge%20for%20Fabric%20%26%20NeoForge&color=F16436"></a>
  <a href="https://github.com/MairwunNx/minecraft-worldapi/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/MairwunNx/minecraft-worldapi?label=release"></a>
  <img alt="Paper 26.3" src="https://img.shields.io/badge/Paper-26.3-F7CF0D">
  <img alt="Fabric 26.3" src="https://img.shields.io/badge/Fabric-26.3-DBD0B4">
  <img alt="NeoForge 26.3" src="https://img.shields.io/badge/NeoForge-26.3-D7742F">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-E76F00">
  <a href="https://github.com/MairwunNx/minecraft-worldapi/actions/workflows/build.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/MairwunNx/minecraft-worldapi/build.yml?branch=master&label=build"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/MairwunNx/minecraft-worldapi"></a>
</p>

🌍 **WorldAPI** puts your Minecraft server on HTTP, or the world you play alone. Drop one jar into Paper, Fabric, or NeoForge, and sites, bots, and AI agents can read the world, the players, and their statistics, follow what happens live, and, with a token, run the game.

[Русская версия](https://github.com/MairwunNx/minecraft-worldapi/blob/master/README.RU.md)

[![Play on Moonlands: pure vanilla, hard mobs, AI, claims. minecraft.mairwunnx.com](https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/og-adv-image.png)](https://minecraft.mairwunnx.com)

WorldAPI feeds the site of Moonlands, my hard survival server with friends: the live player list, the event feed, and the hall of fame. Ask it yourself: `curl https://minecraft.mairwunnx.com/worldapi/api/v1/server`.

## What you get

- 📡 **139 REST operations** for the server and its load, its commands, worlds, blocks one by one or a whole area at once, chests, entities, players online and offline with their inventories, statistics, advancements, recipes, leaderboards, the game’s registries, and the event history.
- ⚡ **A live feed** over WebSocket with 40 topics: joins, deaths, advancements, the console, positions, weather, boss kills, raids, and more.
- 📣 **Webhooks to your chat.** Joins, deaths, advancements, raids, and restarts go to Discord, Telegram, Slack, Microsoft Teams, Google Chat, or any URL, in English, Russian, Spanish, Portuguese, or German. Set one up in game with a few clicks in chat, or in the admin panel.
- 🤖 **An AI agent in one click.** Make an MCP connection in game or in the panel, and copy a ready setup for Claude Code, Codex, Cursor, or OpenCode, for every project on your machine or just one. The agent works through [minecraft-mcp](https://github.com/MairwunNx/minecraft-mcp).
- 🖥️ **An admin panel** in the browser: live load, the console, chat, players, worlds, files, plugins, tokens, webhooks, and the audit log. Everyday work no longer needs SSH.
- ↩️ **Undo for the API.** When an agent or a script sets blocks, fills an area, or changes a chest through the API, one call puts it back, until the server stops.
- 🏆 **Live statistics.** Leaderboards move while people play, not at the next autosave, and any vanilla statistic can be one.
- 🗂️ **Every server file, and the shell.** Find, read, and edit any file on the server, with a syntax check, the diff before you save, and a backup of every version. Upload and download files and whole folders, fetch a plugin from its link, and, once you turn it on, run shell commands in the server folder.
- 🔑 **Safe by default.** A public site reads without a token and never sees coordinates, inventories, or chat. Everything else takes a token with the right permissions.
- 🔌 **Other plugins’ data, too.** Plugins share their own resources and live events through WorldAPI, with a small Java library from Maven Central or with none at all.
- 🎮 **Singleplayer too.** Put the mod in your game, and an AI agent answers questions about the world you’re playing right now: where the nearest village is, what’s in your chests, what you’re looking at.
- 📊 **Grafana dashboards** through [minecraft-exporter](https://github.com/MairwunNx/minecraft-exporter).

## The admin panel

<p align="center">
  <a href="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/overview.png"><img alt="Overview: TPS, tick time, heap, and CPU charts, and the worlds' load" src="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/overview.png" width="49%"></a>
  <a href="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/webhooks-dark.png"><img alt="Webhooks to Discord, Telegram, Slack, Microsoft Teams, Google Chat, and JSON, in the dark theme" src="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/webhooks-dark.png" width="49%"></a>
  <a href="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/mcp-setup.png"><img alt="A new MCP connection with a ready setup for Cursor in one project" src="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/mcp-setup.png" width="49%"></a>
  <a href="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/console-dark.png"><img alt="The live console in the dark theme" src="https://raw.githubusercontent.com/MairwunNx/minecraft-worldapi/master/media/panel/console-dark.png" width="49%"></a>
</p>

## Get started

1. Download the jar for your platform from [Modrinth](https://modrinth.com/plugin/worldapi), [Hangar](https://hangar.papermc.io/MairwunNx/WorldAPI) (Paper), or GitHub ([Paper](https://github.com/MairwunNx/minecraft-worldapi/releases/latest/download/worldapi-paper.jar), [Fabric](https://github.com/MairwunNx/minecraft-worldapi/releases/latest/download/worldapi-fabric.jar), [NeoForge](https://github.com/MairwunNx/minecraft-worldapi/releases/latest/download/worldapi-neoforge.jar)). Put it in `plugins/` of a Paper 26.3 server or in `mods/` of a Fabric or NeoForge one, and restart. Playing alone? [Singleplayer](https://github.com/MairwunNx/minecraft-worldapi/wiki/Singleplayer) connects an AI agent in two minutes.
2. Ask it something: `curl http://localhost:8110/api/v1/server`. Run `/worldapi admin` in game for the admin panel.
3. Before you open port 8110 to the internet, follow [First steps](https://github.com/MairwunNx/minecraft-worldapi/wiki/First-steps) and put it [behind HTTPS](https://github.com/MairwunNx/minecraft-worldapi/wiki/Reverse-proxy).

## Documentation

The [wiki](https://github.com/MairwunNx/minecraft-worldapi/wiki) has everything, step by step.

**For server owners:** [Installation](https://github.com/MairwunNx/minecraft-worldapi/wiki/Installation) · [Singleplayer](https://github.com/MairwunNx/minecraft-worldapi/wiki/Singleplayer) · [First steps](https://github.com/MairwunNx/minecraft-worldapi/wiki/First-steps) · [Tokens and permissions](https://github.com/MairwunNx/minecraft-worldapi/wiki/Tokens-and-permissions) · [Admin panel](https://github.com/MairwunNx/minecraft-worldapi/wiki/Admin-panel) · [Webhooks](https://github.com/MairwunNx/minecraft-worldapi/wiki/Webhooks) · [Configuration](https://github.com/MairwunNx/minecraft-worldapi/wiki/Configuration) · [Reverse proxy](https://github.com/MairwunNx/minecraft-worldapi/wiki/Reverse-proxy) · [Security](https://github.com/MairwunNx/minecraft-worldapi/wiki/Security) · [Monitoring](https://github.com/MairwunNx/minecraft-worldapi/wiki/Monitoring) · [MCP](https://github.com/MairwunNx/minecraft-worldapi/wiki/MCP) · [FAQ](https://github.com/MairwunNx/minecraft-worldapi/wiki/FAQ)

**For developers:** [REST API](https://github.com/MairwunNx/minecraft-worldapi/wiki/REST-API) · [WebSocket](https://github.com/MairwunNx/minecraft-worldapi/wiki/WebSocket) · [Extensions](https://github.com/MairwunNx/minecraft-worldapi/wiki/Extensions) · [Expansions](https://github.com/MairwunNx/minecraft-worldapi/wiki/Expansions) · [Java scripts](https://github.com/MairwunNx/minecraft-worldapi/wiki/Java-scripts) · [Building from source](https://github.com/MairwunNx/minecraft-worldapi/wiki/Building-from-source) · [Architecture](https://github.com/MairwunNx/minecraft-worldapi/wiki/Architecture) · [Development](https://github.com/MairwunNx/minecraft-worldapi/wiki/Development) · [Releasing](https://github.com/MairwunNx/minecraft-worldapi/wiki/Releasing)

## Related projects

- **[Moonlands](https://minecraft.mairwunnx.com)** – the hard-survival server where all of these run.
- **[Minecraft MCP](https://github.com/MairwunNx/minecraft-mcp)** – lets an AI client read and run a server through WorldAPI.
- **[Allay](https://github.com/allay-ai/minecraft)** – an AI helper in the game: ask with `/ask`, right in the chat.
- **[Allay Server](https://github.com/allay-ai/server)** – the backend behind Allay.
- **[Mo’Joins](https://github.com/MairwunNx/mojoins)** – join and quit messages in each player’s language.
- **[Mo’Afks](https://github.com/MairwunNx/moafks)** – a safe AFK mode that doesn’t block the night.
- **[Mo’Bosses](https://github.com/MairwunNx/mobosses)** – monsters that spawn as bosses with classes, abilities, and loot.
- **[minecraft-exporter](https://github.com/MairwunNx/minecraft-exporter)** – Prometheus metrics from WorldAPI.
- **[minecraft-grafana](https://github.com/MairwunNx/minecraft-grafana)** – the Grafana dashboard for WorldAPI.

## Content disclosures

- 🤖 **AI-generated code.** AI agents wrote much of the code.
- 🔌 **AI clients** connect over MCP with a token you issue. WorldAPI runs no model itself.
- 📣 **Webhooks** send events only where you point them: Discord, Telegram, and the rest.
- No telemetry, paid features, or ads.

> 🫡 Made by Pavel Erokhin (Павел Ерохин), aka mairwunnx.
