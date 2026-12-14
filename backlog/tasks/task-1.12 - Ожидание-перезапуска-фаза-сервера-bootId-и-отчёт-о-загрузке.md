---
id: TASK-1.12
title: 'Ожидание перезапуска: фаза сервера, bootId и отчёт о загрузке'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T19:51:07Z'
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
- [x] #1 GET /server отдаёт bootId, новый после каждого перезапуска, и phase starting, running или stopping на Paper, Fabric и NeoForge
- [x] #2 После отсчёта перезапуска phase становится stopping до остановки
- [x] #3 restart и stop возвращают bootId, server.status несёт phase
- [x] #4 GET /server/startup показывает время загрузки, невключившиеся плагины и ошибки по источникам, без строк чата и токенов
- [x] #5 Вики (Server API, WebSocket) и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core: Boot (bootId, phase starting/running/stopping, readyAt, отметка размера logs/latest.log при готовности) в WorldApi; WorldApi.stopping() публикует server.status stopping один раз; все события server.status через Boot.event несут phase и bootId.
2. Restart: колбэк stopping перед остановкой и bootId в RestartStatus (POST/GET/DELETE restart и stop).
3. Paper: ready по ServerLoadEvent(STARTUP) и запасной путь на первом тике; onDisable зовёт stopping. Моды: ready в Runtime.start (SERVER_STARTED), stopping в Runtime.stop.
4. GET /server: bootId, phase, readyAt; вне running ответ собирается без серверного потока (списки пустые, счётчики 0), чтобы не ждать занятый поток.
5. GET /server/startup в core (обе платформы): StartupLog разбирает logs/latest.log с начала до строки Done или отметки готовности (в одиночной игре — с последнего «Starting integrated minecraft server»), WARN/ERROR по источникам, строки только с logs:read, токены через ConsoleLog.clean. notEnabled: Paper — !isEnabled, моды — пусто.
6. Тесты: StartupLogTest, RestartTest, OpenAPI. Проверка форматов логов и фаз на локальных Paper, Fabric, NeoForge.
7. Вики (API-Server, WebSocket), CHANGELOG.md 4.9.0.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Проверено на локальных серверах 26.3 (paper_smoke/fabric_smoke/neoforge_smoke с --keep, затем свой запуск с опросом GET /server каждые 50 мс и POST /server/restart с отсчётом 2 с):
- Paper (с Plan и smoke-плагином): down → starting (~0,3 с, пока включаются остальные плагины; worlds пусты, ответ 200) → running (readyAt) → stopping → down.
- Fabric и NeoForge: down → running → stopping → down. starting на модах не наблюдается: WorldAPI стартует на SERVER_STARTED/ServerStartedEvent, когда сервер уже загружен.
- Вне running /server отвечает без серверного потока (во время загрузки и остановки он занят), списки пустые, счётчики 0.
- /server/startup на всех трёх читает logs/latest.log до строки Done; форматы строк: Paper «[t] [thread/LEVEL]: [Plugin] msg», Fabric «[t] [thread/LEVEL]: msg», NeoForge «[date t] [thread/LEVEL] [logger/]: msg».
- Отчёт о загрузке не хранится: собирается из latest.log текущего запуска.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
GET /server отдаёт bootId (новый при каждом старте), phase (starting/running/stopping) и readyAt. Boot в core хранит фазу: Paper переходит в running по ServerLoadEvent(STARTUP) или на первом тике, моды — на SERVER_STARTED, stopping — по концу отсчёта Restart или в начале остановки. restart/stop (POST, GET, DELETE) возвращают bootId, все события server.status несут phase и bootId. Новый GET /server/startup (server:read, строки — logs:read): время загрузки, невключившиеся плагины, предупреждения и ошибки по источникам из logs/latest.log, без чата, токены вымараны. Тесты: StartupLogTest, RestartTest, ParityTest/OpenAPI; ./gradlew build зелёный; фазы и отчёт проверены на Paper, Fabric и NeoForge. Риск: на модах starting не виден, так как WorldAPI стартует после загрузки.
<!-- SECTION:FINAL_SUMMARY:END -->
