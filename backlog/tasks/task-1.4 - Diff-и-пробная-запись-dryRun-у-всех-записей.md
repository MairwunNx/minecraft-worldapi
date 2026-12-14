---
id: TASK-1.4
title: Diff и пробная запись (dryRun) у всех записей
status: To Do
assignee: []
created_date: '2026-12-14T16:41:33Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.1
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1400
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сейчас запись отвечает только «+3 −1 строк» (`lineDiff` считает мультимножества строк). Claude Code после правки показывает изменённый кусок, и модели не нужно перечитывать файл. Ещё описание инструмента велит подтверждать запись у человека, но показать ему нечего.

## Что сделать

- **`FileWritten.diff`:** unified diff с заголовками `@@ -a,b +c,d @@` и 3 строками контекста, обрезанный до 8 КиБ (`diffTruncated: true`). Diff по строкам (Myers) — своя небольшая реализация в core, без новой библиотеки. На файлах длиннее 10 000 строк — упрощённо, по совпадающим началу и концу.
- **`dryRun: true`** в `/files/write`, `/files/edit`, `/files/set` и в загрузке текстового файла (TASK-1.10). Всё проверяется: права, `expectedSha256`, правки, синтаксис (TASK-1.5). Ничего не пишется. В ответе `dryRun: true`, diff и sha256 того, что было бы записано. Аудит пробную запись не пишет.
- **`added` и `removed`** считаются из diff, `lineDiff` уходит.
- **Списки** (`ops.json` и другие, `applyList`): `dryRun` показывает diff текста, который прислал клиент, и ничего не применяет.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Ответ каждой записи несёт unified diff с номерами строк, обрезанный по размеру с пометкой
- [ ] #2 dryRun в write, edit и set ничего не пишет, не трогает бэкапы и аудит и возвращает diff и sha256 результата
- [ ] #3 dryRun с устаревшим expectedSha256 отвечает 409, как настоящая запись
- [ ] #4 Тесты на diff (вставка, удаление, конец файла без переноса, CRLF), вики и CHANGELOG.md обновлены
<!-- AC:END -->
