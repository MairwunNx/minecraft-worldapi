---
id: TASK-1.4
title: Diff и пробная запись (dryRun) у всех записей
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:33Z'
updated_date: '2026-12-14T17:32:12Z'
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
- [x] #1 Ответ каждой записи несёт unified diff с номерами строк, обрезанный по размеру с пометкой
- [x] #2 dryRun в write, edit и set ничего не пишет, не трогает бэкапы и аудит и возвращает diff и sha256 результата
- [x] #3 dryRun с устаревшим expectedSha256 отвечает 409, как настоящая запись
- [x] #4 Тесты на diff (вставка, удаление, конец файла без переноса, CRLF), вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core/files/TextDiff.kt: строки с окончаниями, общий префикс и суффикс, Myers на середине (до 10 000 строк и ограниченного D, иначе упрощённо), unified diff с 3 строками контекста, «\ No newline at end of file», обрезка до 8 КиБ по границе строки; added/removed из полного diff.
2. FileWritten: diff, diffTruncated, dryRun; FileWrite/FileEdit/FileSet: dryRun.
3. ServerFiles.check — проверка expectedSha256 и папки без записи; write использует её.
4. FileRoutes.save/applyList: dryRun проверяет права, sha и правки, ничего не пишет и не применяет, отвечает sha256 и размером результата; ApiCall.audited=false для успешной пробы; lineDiff удалить.
5. Тесты: TextDiffTest в core (вставка, удаление, конец без переноса, CRLF, обрезка, большие файлы), FileRoutesTest (dryRun не пишет, не бэкапит, не аудитит, 409 на устаревший sha).
6. WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, локальный Paper, панель и minecraft-mcp generate/typecheck, вики, CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Diff — своя реализация в core/files/TextDiff.kt: общий префикс и суффикс, Myers между ними (до 10 000 строк и 1 000 изменённых строк, иначе середина целиком заменена), строки сравниваются с окончаниями, печатаются без \r, «\ No newline at end of file» как в diff -u. Обрезка до 8 КиБ по строке, слишком длинная единственная строка обрезается с «…». added/removed считаются по полному diff, lineDiff удалён.
dryRun: FileWrite/FileEdit/FileSet.dryRun; ServerFiles.check проверяет expectedSha256 и папку без записи, write пользуется ею. Списки (ops.json и т. п.) при dryRun показывают diff присланного текста и не применяются, server:console по-прежнему нужен.
Аудит: ApiCall.audited = false только у успешной пробы. Отказанная проба (403, 400, 409) остаётся в журнале с detail «dry run…» — попытки без прав видны владельцу.
Проверено: TextDiffTest (10, включая случайные правки против LCS и применение патча), FileRoutesTest, ./gradlew build с игровыми тестами, paper_smoke, fabric_smoke, neoforge_smoke; на локальном Paper 26.3 через curl: set/edit/write с dryRun, 409 на устаревший sha, файл и бэкапы не тронуты, ops.json dryRun, настоящая запись и whitelist.json через сервер с diff, журнал аудита. minecraft-mcp: generate и typecheck проходят, сгенерированное не коммитилось. Загрузка текста (TASK-1.10) и синтаксис (TASK-1.5) ещё не сделаны — dryRun подключат они.

Решение владельца 2026-12-14: отказанные пробы (403, 400, 409) остаются в аудите с пометкой «dry run», успешные не пишутся. dryRun и diff в инструментах minecraft-mcp — отдельной задачей в его эпике (там это TASK-1.4 «edit_file: пробная запись, diff…»).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Каждая запись (/files/write, /files/edit, /files/set) отвечает unified diff (`diff`, 3 строки контекста, до 8 КиБ с `diffTruncated`); added и removed считаются по нему. `dryRun: true` проверяет права, expectedSha256 и правки, отвечает diff, sha256 и размером результата и ничего не пишет: ни файла, ни бэкапа, ни записи в аудите (отказанные пробы в аудит попадают). Diff — своя реализация Myers в core без библиотек. Проверено тестами, полной сборкой, смоуками трёх платформ и curl на локальном Paper. Вики (API-Files) и CHANGELOG.md обновлены. Остаётся: подключить dryRun к загрузке (TASK-1.10) и проверке синтаксиса (TASK-1.5), показать diff в панели (TASK-1.14), передать dryRun в инструменты minecraft-mcp.
<!-- SECTION:FINAL_SUMMARY:END -->
