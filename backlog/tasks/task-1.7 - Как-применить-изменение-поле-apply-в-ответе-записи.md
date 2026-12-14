---
id: TASK-1.7
title: 'Как применить изменение: поле apply в ответе записи'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T18:12:00Z'
labels:
  - files
  - server
milestone: m-0
dependencies: []
parent_task_id: TASK-1
priority: medium
type: feature
ordinal: 1700
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сейчас `note` — общий текст платформы (`configNote`). Агенту нужно знать для конкретного файла, что делать после записи: ничего, команду или перезапуск. Тогда он сам выбирает `run_command` или `restart_server`.

## Что сделать

- **`FileWritten.apply`:** `{how: "none" | "command" | "restart", command?, reason}`. Ответы операций с файлами (TASK-1.8) и загрузки (TASK-1.10) тоже несут `apply`.
- **Правила на Paper:** `server.properties`, `bukkit.yml`, `spigot.yml`, `commands.yml`, `config/paper-*.yml` — restart. Файл в папке данных плагина (`configFolders`) — `command`, если каталог команд (`CommandCatalog`) знает у этого плагина подкоманду reload (по usage или подкомандам), иначе restart. `<мир>/datapacks/**` — `command: "minecraft:reload"`. Списки (`ops.json` и другие) — none, сервер уже применил. jar в `plugins/` — restart.
- **Правила на модах:** `server.properties` и `config/**` — restart. NeoForge сам перечитывает свои конфиги при изменении файла: проверить по коду NeoForge, какие (`serverconfig`, `*-server.toml`), и для них — none. jar в `mods/` — restart.
- **`note` остаётся,** короче, для того, что правила не покрыли.
- WorldAPI ничего не выполняет сам: решает агент или человек.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Запись server.properties отвечает apply restart, запись конфига плагина с reload-командой — apply command с этой командой
- [x] #2 Запись в datapacks отвечает apply command minecraft:reload, запись ops.json — apply none
- [x] #3 На NeoForge конфиги, которые мод перечитывает сам, отвечают apply none, это проверено по коду NeoForge
- [x] #4 Тесты на правила, вики и CHANGELOG.md обновлены
- [x] #5 На модах конфиг мода с reload-командой отвечает apply command с этой командой
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core: ApplyChange {how: none|command|restart, command?, reason} и FileWritten.apply (необязательное: без правила его нет, тогда note).
2. core files/Apply.kt — чистые правила: общие (списки → none, <мир с level.dat>/datapacks/** → command minecraft:reload), Paper (server.properties, bukkit.yml, spigot.yml, commands.yml, help.yml, permissions.yml, config/paper-*.yml, <мир>/paper-world.yml → restart; plugins/*.jar → restart; папка данных плагина → command с reload-командой из CommandCatalog по имени или usage, иначе restart), моды (конфиги, которые загрузчик перечитывает сам → none; server.properties, config/** и mods/*.jar → restart).
3. WorldApi.applyFor(file, relative): Paper собирает папки плагинов и каталог команд на главном потоке; ModApi спрашивает Loader.reloadsItself(): NeoForge — ModConfigs.getFileMap() без STARTUP, по getFullPath, пусто при disableConfigWatcher (проверено по FML 12.0.17: ConfigTracker.openConfig ставит ConfigWatcher на каждый открытый конфиг); Fabric — ничего.
4. FileRoutes.save/applyList: apply в ответе, и для dryRun тоже; note короче, для непокрытого.
5. Тесты: ApplyTest в core, FileRoutesTest на Paper; WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test; локальный Paper (плагин с reload) и NeoForge (neoforge-local.toml → none).
6. Вики API-Files, CHANGELOG.md, minecraft-mcp — не в этой задаче.

7. По решению владельца: reload-команда мода на Fabric и NeoForge, как у плагинов Paper.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
- Правила — чистые функции в core/files/Apply.kt; платформы дают данные: Paper — папки плагинов и каталог команд на главном потоке, моды — Loader.reloadsItself().
- reload-команда плагина: своя команда *reload, слово reload в usage или подкоманда из автодополнения консоли (tabComplete с пустым аргументом). Без автодополнения Plan давал restart: его /plan не пишет usage.
- NeoForge по коду FML 12.0.17 (NeoForge 26.3.0.119): ConfigTracker.openConfig ставит ConfigWatcher на каждый открытый конфиг, если в fml.toml не стоит disableConfigWatcher; типы в 26.3 — LOCAL, CLIENT, SYNCED, STARTUP. STARTUP читается до регистрации, поэтому restart. Путь берётся из ModConfig.getFullPath, так что копия synced-конфига в <мир>/syncedconfig тоже попадает.
- apply не приходит, когда правило не знает файл; note тогда — короткий configNote платформы, иначе «Saved.».
- Проверено на локальных серверах: Paper 26.3-277 с Plan — server.properties и paper-global restart, plugins/Plan/** → command «plan reload» (выполнилась), world/datapacks → minecraft:reload (выполнилась), ops.json none, plugins/*.jar restart. NeoForge 26.3.0.119 — запись config/neoforge-local.toml отвечает none, и в debug.log «Config file neoforge-local.toml changed, re-loading»; fml.toml и server.properties restart. Fabric — config/** и mods/*.jar restart, datapacks command, списки none.
- MCP (minecraft-mcp) новое поле пока не описывает: npm run generate там — отдельно.

- Решение владельца (2026-12-14): на модах искать reload-команду мода так же, как у плагинов Paper. Конфиг сопоставляется моду по id (config/<id>, <id>.*, <id>-*), команды — по source в каталоге. Порядок: конфиг, который NeoForge перечитывает сам → none; reload-команда мода → command; иначе restart. Проверено на Fabric с Chunky: config/chunky/config.json → command «chunky reload», команда выполнилась («Successfully reloaded configuration»).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Ответ любой записи (/files/write, /files/edit, /files/set, и для dryRun) несёт apply: {how: none|command|restart, command?, reason}. Правила: списки — none; <мир>/datapacks/** — command minecraft:reload; на Paper конфиги сервера и Paper, jar в plugins/ — restart, файл в папке плагина — его reload-команда из каталога команд (по имени, usage или автодополнению), иначе restart; на модах конфиги, которые NeoForge перечитывает сам (по ConfigTracker, без STARTUP и при включённом наблюдателе), — none, server.properties, остальной config/** и mods/*.jar — restart. Без правила apply нет, а note короче. WorldAPI ничего не выполняет. Тесты ApplyTest и FileRoutesTest, openapi.json, вики API-Files и CHANGELOG обновлены; поведение проверено на локальных Paper, NeoForge и Fabric. TASK-1.8 и TASK-1.10 должны передавать apply в своих ответах через api.applyFor.
<!-- SECTION:FINAL_SUMMARY:END -->
