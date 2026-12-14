---
id: TASK-1.16
title: 'Итог 4.9.0: проверка на трёх платформах и описание'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:35Z'
updated_date: '2026-12-14T21:59:43Z'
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
- [x] #1 Smoke-скрипты трёх платформ проходят с проверками новых эндпоинтов
- [x] #2 Сценарий агента пройден на локальном Paper, результат в notes
- [x] #3 README.md, README.RU.md, MODRINTH.md, вики и CHANGELOG.md 4.9.0 описывают новое
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Smoke-скрипты: общий --check у paper/fabric/neoforge_smoke.py и .claude/scripts/worldapi_checks.py — конфиг с токеном и shell.enabled до старта, затем /server (phase, bootId), /server/startup, запись с dryRun и invalid_syntax, список с depth, поиск, upload и zip, операции, zip-скачивание, shell. Команды в CLAUDE.md.
2. Сценарий агента на Paper в Docker через curl: поиск spawn-radius → dryRun → запись → apply → перезапуск → новый bootId → /server/startup → fetch jar с Modrinth → удаление. Итог в notes.
3. README.md, README.RU.md, MODRINTH.md: строка про файлы и оболочку в «What you get».
4. CHANGELOG.md 4.9.0: вступление и группы вместо списка подзадач.
5. Вики: Security, MCP, сверка таблиц эндпоинтов с docs/openapi.json, команды smoke в Development.
6. ./gradlew build, коммит, пуш репозитория и вики.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Smoke: --check у трёх smoke-скриптов и .claude/scripts/worldapi_checks.py (config.yml с токеном owner, свободным портом и shell.enabled до старта; после старта — /server phase running и bootId, /server/startup, PUT /files/write с created, dryRun с diff без записи и invalid_syntax на битом YAML, GET /files depth=3, /files/search grep, PUT /files/upload файла с sha256 и zip с extract, POST /files/operations copy/move/delete, GET /files/download zip папки, GET и POST /server/shell с cwd, удаление папки). Paper 26.3 с Plan и smoke-плагином, Fabric 26.3 с Fabric API, NeoForge 26.3: все три OK.

Сценарий агента на Paper 26.3 в Docker (itzg/minecraft-server:java25, jar из сборки, токен owner, shell.enabled), curl:
- spawn-radius в конфигах 26.3 нет: GET /files/search?grep=spawn-radius — 0 файлов из 187. Взят spawn-protection: /files/search?grep=spawn-protection&name=*.properties → server.properties, строка 65.
- /files/read с grep дал sha256 → POST /files/edit с dryRun: diff -spawn-protection=16 +spawn-protection=0, apply {how: restart, reason: "The server reads server.properties at start."}, ничего не записано.
- Та же правка без dryRun: тот же diff, backup в backups/server.properties/, apply restart.
- POST /server/restart countdownSeconds 5 вернул текущий bootId; опрос /server: running:8f922c4c → нет ответа → running:2fde6b92 за 16 с. Значение после перезапуска — spawn-protection=0.
- GET /server/startup: новый bootId, loadSeconds 3.99, notEnabled [], 0 ошибок, 4 предупреждения от Minecraft (offline mode), previous — прошлый запуск.
- POST /files/fetch Chunky-Paper-1.5.120.jar с cdn.modrinth.com в plugins/: 200, sha256 совпал с локальной загрузкой, apply restart.
- POST /files/operations delete этого jar: permanent true, apply restart; в plugins/ остался только WorldAPI.
- POST /server/shell "df -h . && ls plugins" в контейнере: exit 0 за 4 мс.
- Повторный перезапуск с опросом раз в 200 мс: running → нет ответа → running. stopping через REST не виден: отсчёт кончается вызовом stopping() и shutdown() в одном вызове на потоке сервера, а HTTP-сервер закрывается при выключении плагинов сразу после. Вики API-Server и CHANGELOG поправлены: stopping приходит событием server.status, а /server обычно сразу перестаёт отвечать.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Эпик закрыт проверкой и описанием 4.9.0.

- Smoke-скрипты Paper, Fabric и NeoForge получили --check: .claude/scripts/worldapi_checks.py до старта пишет config.yml WorldAPI (токен owner, свободный порт, shell.enabled), после старта проверяет phase и bootId, отчёт о загрузке, запись с dryRun и invalid_syntax, дерево, поиск, загрузку файла и zip, операции, zip-скачивание и shell. На 26.3 проходят все три платформы. Команды — в CLAUDE.md и на странице вики Development.
- Сценарий агента пройден на Paper 26.3 в Docker, подробности в notes. Ключа spawn-radius в 26.3 нет, поэтому сценарий правил spawn-protection.
- В README.md, README.RU.md и MODRINTH.md строка про конфиги заменена строкой про все файлы и оболочку, а счёт операций исправлен со 129 на 139.
- CHANGELOG.md 4.9.0 теперь начинается вступлением и делится на группы: файлы, хост и перезапуски, панель.
- Вики: в Security добавлены /files/fetch и лимит загрузок, в MCP — раздел о том, как агент ведёт сервер, и обновлён совет о правах. API-Server больше не обещает, что /server отвечает stopping. Development получил команды с --check. Таблицы эндпоинтов совпадают с docs/openapi.json.

Риск: на Paper /server почти не успевает ответить stopping, потому что HTTP-сервер закрывается сразу после отсчёта. Документация теперь говорит об этом прямо. minecraft-mcp ждёт выпуска 4.9.0 для live-check и инструментов файлов.
<!-- SECTION:FINAL_SUMMARY:END -->
