---
id: TASK-1.17
title: Прошлый отчёт о загрузке в GET /server/startup
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T19:55:07Z'
updated_date: '2026-12-14T19:58:25Z'
labels:
  - server
milestone: m-0
dependencies: []
parent_task_id: TASK-1
priority: medium
type: feature
ordinal: 3600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец выбрал из вариантов хранения отчёта о загрузке (после TASK-1.12) только последний прошлый: агенту после обновления плагина или мода нужно сравнение «до и после» перезапуска, а история не нужна. Сейчас GET /server/startup собирается из logs/latest.log и описывает только текущий запуск, лог прошлого уходит в .log.gz.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 GET /server/startup отдаёт previous: отчёт прошлого запуска с его bootId, или ничего, если прошлого не было
- [x] #2 Отчёт сохраняется в папке данных WorldAPI, куда /files не достаёт, и переживает перезапуск на Paper, Fabric и NeoForge
- [x] #3 Строки previous видны только с logs:read, как у текущего отчёта
- [x] #4 Вики (Server API) и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core: Startups хранит startup.json в папке данных WorldAPI (Paper: plugins/WorldAPI, моды: worldapi/ в сохранении мира, рядом с базой и tokens.yml); previous читается один раз до того, как текущий запуск его заменит.
2. WorldApi.ready() после перехода в running собирает отчёт в отдельном потоке и сохраняет его (запись через временный файл и atomic move).
3. GET /server/startup добавляет previous; строки текущего и прошлого отчёта только с logs:read.
4. Тест Startups, OpenAPI, проверка на Paper, Fabric, NeoForge двумя запусками подряд.
5. Вики, CHANGELOG.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Проверено двумя запусками подряд на Paper, Fabric и NeoForge 26.3: второй запуск отдаёт previous с bootId первого; файлы plugins/WorldAPI/startup.json и world/worldapi/startup.json. С токеном [server:read, server:control] без logs:read строки и в текущем, и в previous скрыты. Если прошлый запуск упал до готовности, previous остаётся от последнего готового (его bootId это показывает).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
GET /server/startup отдаёт previous — отчёт прошлого запуска. Startups хранит один startup.json в папке данных WorldAPI (Paper: plugins/WorldAPI, моды: worldapi/ в сохранении мира), читает его один раз при старте и перезаписывает отчётом текущего запуска, когда сервер готов (в отдельном потоке, атомарной заменой). Строки previous видны только с logs:read. Тест в StartupLogTest, OpenAPI обновлён, ./gradlew build зелёный, проверено на трёх платформах двумя запусками.
<!-- SECTION:FINAL_SUMMARY:END -->
