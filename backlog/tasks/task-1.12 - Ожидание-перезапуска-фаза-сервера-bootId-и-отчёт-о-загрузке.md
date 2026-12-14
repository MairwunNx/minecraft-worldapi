---
id: TASK-1.12
title: 'Ожидание перезапуска: фаза сервера, bootId и отчёт о загрузке'
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
labels:
  - server
milestone: m-0
dependencies: []
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 2200
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Вопрос владельца: как WorldAPI поймёт, что ждут загрузки сервера, если сам стартует вместе с ним? Ответ: WorldAPI ничего не ждёт. Ждёт клиент (minecraft-mcp, панель), а WorldAPI в каждом процессе честно говорит, какой это процесс и в каком он состоянии. Схема такая: клиент запомнил `bootId` → запланировал перезапуск → `/server` сначала отвечает `phase: stopping`, потом не отвечает, потом отвечает новым `bootId` с `starting`, а затем `running`. Откат после неудачного старта не нужен.

## Что сделать

- **`GET /server`:** `bootId` (случайный при каждом старте процесса) и `phase`. `starting` — WorldAPI уже слушает, сервер ещё грузится. `running` — сервер загрузился: Paper `ServerLoadEvent` (STARTUP), Fabric `SERVER_STARTED`, NeoForge `ServerStartedEvent`. `stopping` — отсчёт `Restart` кончился или пошла остановка. Добавить `readyAt`. `startedAt` остаётся.
- **Проверить,** что `/server` отвечает в `starting` до загрузки миров (поля пустые, а не 500). Если на Paper WorldAPI включается уже после загрузки, `starting` просто не наблюдается — записать в notes.
- **`POST /server/restart` и `/server/stop`** возвращают текущий `bootId`. Событие `server.status` на WebSocket несёт `phase`.
- **`GET /server/startup`** (`server:read`, строки — `logs:read`): `bootId`, `startedAt`, `readyAt`, длительность загрузки, плагины или моды, которые не включились (Paper: `!plugin.isEnabled`), и по каждому источнику (`[Name]` в строке) число ошибок и предупреждений с начала загрузки и до 5 первых строк каждого. Источник — `logs/latest.log` с начала файла: буфер консоли не видит строк до старта WorldAPI. Берутся только WARN и ERROR, чат туда не попадает. Токены вымарываются.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 GET /server отдаёт bootId, новый после каждого перезапуска, и phase starting, running или stopping на Paper, Fabric и NeoForge
- [ ] #2 После отсчёта перезапуска phase становится stopping до остановки
- [ ] #3 restart и stop возвращают bootId, server.status несёт phase
- [ ] #4 GET /server/startup показывает время загрузки, невключившиеся плагины и ошибки по источникам, без строк чата и токенов
- [ ] #5 Вики (Server API, WebSocket) и CHANGELOG.md обновлены
<!-- AC:END -->
