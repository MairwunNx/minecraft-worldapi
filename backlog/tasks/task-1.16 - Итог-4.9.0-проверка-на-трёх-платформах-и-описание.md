---
id: TASK-1.16
title: 'Итог 4.9.0: проверка на трёх платформах и описание'
status: To Do
assignee: []
created_date: '2026-12-14T16:41:35Z'
updated_date: '2026-12-14T19:40:47Z'
labels:
  - docs
milestone: m-0
dependencies:
  - TASK-1.1
  - TASK-1.2
  - TASK-1.3
  - TASK-1.4
  - TASK-1.5
  - TASK-1.6
  - TASK-1.7
  - TASK-1.8
  - TASK-1.9
  - TASK-1.10
  - TASK-1.11
  - TASK-1.12
  - TASK-1.13
  - TASK-1.14
  - TASK-1.15
parent_task_id: TASK-1
priority: medium
type: chore
ordinal: 2600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Закрыть эпик: всё проверено на настоящих серверах и описано для владельцев серверов. Релиз запускает только владелец.

## Что сделать

- **Smoke-скрипты** Paper, Fabric и NeoForge (`.claude/scripts/`): где можно, проверить новые эндпоинты. Список с глубиной, поиск, запись с `dryRun`, операции, загрузка, zip, `shell` при `shell.enabled` в тестовом конфиге, `phase: running`.
- **Сценарий агента на локальном Paper в Docker** через curl, от начала до конца: найти `spawn-radius` → `dryRun` → запись → `apply` → перезапуск → ожидание нового `bootId` → отчёт о загрузке → `fetch` jar с Modrinth → удаление. Результат — в notes.
- **README.md, README.RU.md и MODRINTH.md:** одна строка в «What you get» про файлы и оболочку.
- **CHANGELOG.md:** раздел 4.9.0 — единый текст для владельцев серверов, а не список подзадач.
- **Вики:** Security (`host:execute`, `shell.enabled`, `files.hidden`, что видит `files:read` теперь), MCP. Сверить таблицы эндпоинтов с `docs/openapi.json`.
- Сказать владельцу, что 4.9.0 готова к релизу, и что minecraft-mcp ждёт её для live-check.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Smoke-скрипты трёх платформ проходят с проверками новых эндпоинтов
- [ ] #2 Сценарий агента пройден на локальном Paper, результат в notes
- [ ] #3 README.md, README.RU.md, MODRINTH.md, вики и CHANGELOG.md 4.9.0 описывают новое
<!-- AC:END -->
