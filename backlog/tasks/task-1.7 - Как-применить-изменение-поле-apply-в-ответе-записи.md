---
id: TASK-1.7
title: 'Как применить изменение: поле apply в ответе записи'
status: In Progress
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T17:59:59Z'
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
- [ ] #1 Запись server.properties отвечает apply restart, запись конфига плагина с reload-командой — apply command с этой командой
- [ ] #2 Запись в datapacks отвечает apply command minecraft:reload, запись ops.json — apply none
- [ ] #3 На NeoForge конфиги, которые мод перечитывает сам, отвечают apply none, это проверено по коду NeoForge
- [ ] #4 Тесты на правила, вики и CHANGELOG.md обновлены
<!-- AC:END -->
