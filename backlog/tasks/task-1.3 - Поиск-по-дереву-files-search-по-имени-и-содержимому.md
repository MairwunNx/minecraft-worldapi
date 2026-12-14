---
id: TASK-1.3
title: 'Поиск по дереву: /files/search по имени и содержимому'
status: To Do
assignee: []
created_date: '2026-12-14T16:41:33Z'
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
- [ ] #1 GET /files/search по name возвращает файлы по glob со всего дерева
- [ ] #2 GET /files/search с grep возвращает файлы и строки с номерами, совместимыми с /files/read
- [ ] #3 filesOnly возвращает только пути и число совпадений
- [ ] #4 Закрытые пути, files.hidden, бинарные и логи без logs:read не попадают в результат
- [ ] #5 Исчерпанный бюджет даёт частичный ответ с причиной в truncated, а не ошибку
- [ ] #6 Тесты на бюджет, таймаут регулярки и права, вики и CHANGELOG.md обновлены
<!-- AC:END -->
