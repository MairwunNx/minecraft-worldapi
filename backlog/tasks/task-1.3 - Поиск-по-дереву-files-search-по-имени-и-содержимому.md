---
id: TASK-1.3
title: 'Поиск по дереву: /files/search по имени и содержимому'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:33Z'
updated_date: '2026-12-14T17:21:19Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.2
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1300
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Главное, чего не хватает агенту, — найти файл самому. На «поменяй радиус спавна» он сейчас угадывает путь. Нужен аналог Glob и Grep из Claude Code: один вызов по всему дереву.

## Что сделать

- **`GET /files/search`:** `path` (откуда искать, по умолчанию папка сервера), `name` (glob из TASK-1.2), `grep`, `regex`, `context` 0–5, `limit` (совпадающих строк, по умолчанию 100, до 1000), `filesOnly` (только пути и число совпадений, как `rg -c`).
- **Без `grep`:** поиск файлов по имени. Пути с размером и временем изменения, по алфавиту.
- **С `grep`:** `{files: [{path, matches, lines: [{line, text}]}], scanned, truncated}`. Номера строк те же, что у `/files/read` (`offset`). Строка длиннее 500 символов режется вокруг совпадения.
- **Что пропускается:** закрытые пути, `files.hidden`, `logs/` без `logs:read`, бинарные файлы и файлы больше `limits.searchFileBytes` (8 МиБ). Логи в `.gz` читаются, если путь их явно задаёт.
- **Бюджет:** просмотрено файлов `limits.searchFiles` (20 000), прочитано байт (256 МиБ), время 10 с. Когда что-то кончилось, ответ частичный с `truncated: "files" | "bytes" | "time"` и советом сузить `path` или `name`.
- **Регулярка** с тем же таймаутом, что у `Timed` в `ServerFiles`. Без `regex` — подстрока без учёта регистра.
- **Права:** `files:read` или `logs:read`, каждый видит своё, как у `/files`.
- Поиск идёт на IO-диспетчере, не на потоке сервера.

Проверка на живом примере: `grep: "spawn-radius|spawn_radius", regex: true` находит `server.properties` одной строкой.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 GET /files/search по name возвращает файлы по glob со всего дерева
- [x] #2 GET /files/search с grep возвращает файлы и строки с номерами, совместимыми с /files/read
- [x] #3 filesOnly возвращает только пути и число совпадений
- [x] #4 Закрытые пути, files.hidden, бинарные и логи без logs:read не попадают в результат
- [x] #5 Исчерпанный бюджет даёт частичный ответ с причиной в truncated, а не ошибку
- [x] #6 Тесты на бюджет, таймаут регулярки и права, вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. ServerFiles.search в core: обход дерева по именам путей, фильтры denied/hidden/ссылки/видимость (logs:read), glob name относительно path, grep построчно с теми же номерами, что у read, контекст, обрезка строк до 500 символов вокруг совпадения, бюджет (файлы, байты, время) и limit с причиной в truncated; Timed с дедлайном на файл (grep_timeout), ссылки на папки не обходятся.
2. Limits: searchFiles, searchBytes, searchFileBytes в WorldApiConfig и config.yml.
3. GET /files/search в FileRoutes (core, значит и для модов), модели FileSearch/FoundFile/FoundLine, docs/openapi.json.
4. Тесты: FilesTest (имя, grep, filesOnly, контекст, бюджеты, таймаут регулярки, gz, длинные строки), FileRoutesTest (права, hidden, logs).
5. Проверка на локальном Paper (spawn-radius в server.properties) и модах; вики API-Files и Configuration, CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Сделано: ServerFiles.search (core), GET /files/search в FileRoutes (core, поэтому и в модах; ParityTest сходится), limits.searchFiles/searchBytes/searchFileBytes. Порядок путей по имени, ссылки на папки не обходятся, gz читается, когда path — сам файл или name упоминает gz. Регулярка: дедлайн Timed на файл 5 с (как у /files/read) → 400 grep_timeout; общий дедлайн 10 с → truncated "time". limit тоже даёт truncated "limit" с hint.
Проверка: ./gradlew build зелёный (тесты, игровые тесты обоих загрузчиков). Живой Paper 26.3-277 со смоук-плагинами и Plan: поиск по имени, grep с контекстом, filesOnly, logs и .gz, plugins/WorldAPI → 403, worldapi.db по имени не находится. Живой Fabric 26.3: то же, config/worldapi → 403.
Пример из описания: в 26.3 spawn-radius нет в server.properties (радиус спавна — правило игры в level.dat, бинарный), поэтому grep "spawn-radius|spawn_radius" ничего не находит; "spawn-protection" находит server.properties одной строкой (65).

Решение владельца (2026-12-14): поиск остаётся как есть. Радиус спавна агент меняет через правила игры, а не через файлы; подсказок о правилах в /files/search не добавляем.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
GET /files/search ищет файлы по glob в name и текст по grep (подстрока или regex), с контекстом 0–5, номерами строк как у /files/read и обрезкой строк до 500 символов вокруг совпадения; filesOnly даёт пути и число совпадений. Пропускает закрытое, files.hidden, logs/ без logs:read, бинарные, файлы больше limits.searchFileBytes и непрошенные .gz. Бюджет (searchFiles, searchBytes, 10 с) и limit дают частичный ответ с truncated и hint. Тесты в FilesTest и FileRoutesTest, проверено на живых Paper и Fabric; вики API-Files и CHANGELOG.md обновлены.
<!-- SECTION:FINAL_SUMMARY:END -->
