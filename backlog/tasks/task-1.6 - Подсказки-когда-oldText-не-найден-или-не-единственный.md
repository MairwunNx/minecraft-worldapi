---
id: TASK-1.6
title: Подсказки, когда oldText не найден или не единственный
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T17:57:14Z'
labels:
  - files
milestone: m-0
dependencies: []
parent_task_id: TASK-1
priority: medium
type: feature
ordinal: 1600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сейчас `edit_not_found` говорит только «isn't in the file; read it again». Агенты чаще всего ошибаются здесь: отступ, табы, хвостовые пробелы, номер строки `12<tab>`, скопированный из `/files/read`. Без подсказки они перечитывают файл и пробуют снова, а это лишний контекст.

## Что сделать

- **`edit_not_found`:** найти ближайший фрагмент, сравнивая построчно без учёта пробелов, и вернуть в деталях ошибки: номер строки, фрагмент с номерами, как у `/files/read`, и причину. Причины: отступ другой (на сколько пробелов), табы вместо пробелов, хвостовые пробелы, другие кавычки, другие переносы строк, ничего похожего.
- **Номера строк в `oldText`:** если каждая строка `oldText` начинается с `^\s*\d+\t` и без них текст находится ровно один раз, правка проходит, номера снимаются и с `newText`, а ответ несёт заметку.
- **`edit_not_unique`:** номера строк всех вхождений, до 20, чтобы агент добавил соседнюю строку.
- **Ошибка правки N из нескольких** говорит, что ни одна правка не применена (all or none).
- Если у `ApiException` нет места для деталей, добавить поле `details` в тело ошибки, не ломая `error` и `message`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 edit_not_found возвращает ближайший фрагмент с номерами строк и названную причину расхождения
- [x] #2 Правка с номерами строк из /files/read проходит, если без них текст однозначен, с заметкой в ответе
- [x] #3 edit_not_unique перечисляет номера строк вхождений
- [x] #4 Тесты на каждую причину, вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core/files/EditHints.kt: поиск ближайшего фрагмента. Сначала без учёта пробелов и кавычек (текст без пробелов с картой позиций, indexOf), затем причины построчно: line_endings, indentation (на сколько), tabs, trailing_spaces, quotes, spaces, line_breaks. Иначе построчное совпадение и похожесть строк (Левенштейн по самой длинной строке) — text, иначе nothing_similar.
2. ConfigValues.edit: номера строк из /files/read (^\s*\d+\t в каждой строке oldText) снимаются, если без них текст встречается ровно один раз; с newText тоже; заметка в warnings ответа. edit_not_unique — номера строк вхождений, до 20. Ошибка правки N из нескольких говорит, что ничего не применено.
3. ApiException/ErrorDetail: поле edit (EditProblem: edit, reasons, line, closest, occurrences, count), как syntax у invalid_syntax. Сообщение несёт причину и фрагмент — MCP показывает только code и message.
4. Тесты в core (EditHintsTest) на каждую причину, номера строк, not_unique, all or none; FileRoutesTest — тело ошибки.
5. WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, локальный Paper/Fabric/NeoForge с curl, вики API-Files, CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Подсказки — core/files/EditHints.kt: сначала поиск без пробелов и видов кавычек (текст без пробелов с картой позиций), потом причины построчно; первая строка может начинаться внутри отступа, последняя кончаться до хвостовых пробелов, как при точном совпадении. Иначе — строки, равные без пробелов, голосуют за начало (строки короче 3 символов не голосуют), иначе самая похожая строка по Левенштейну (≥ 0.6, файлы до 5 000 строк). Кроме причин из описания добавлены spaces (пробелы внутри строки), line_breaks и text (другие слова, с номером строки).
Детали ошибки — поле error.edit (EditProblem: index, reasons, line, endLine, closest, lines, count), рядом с error.syntax у invalid_syntax, а не общее details: так у каждого кода своя схема в OpenAPI. Фрагмент повторяется в message: minecraft-mcp показывает агенту только code и message.
Номера строк: каждая строка oldText с ^[ \t]*\d+\t, текст без них ровно один раз — номера снимаются с oldText и строк newText, где они есть; заметка в warnings ответа. Если файл сам содержит такой текст, точное совпадение идёт первым.
Проверено: EditHintsTest (10 тестов, каждая причина, номера, not_unique до 20, all or none, CRLF), FileRoutesTest (тело ошибки и warnings), ./gradlew build с игровыми тестами, WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, смоуки Paper, Fabric, NeoForge; curl на локальном Paper 26.3 (indentation, quotes, text, not_unique, вторая правка из двух, номера строк с настоящей записью, trailing_spaces) и на Fabric (tabs, номера). minecraft-mcp: generate и typecheck проходят, сгенерированное не коммитилось.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
`/files/edit` объясняет промах. `edit_not_found` несёт `error.edit`: ближайший фрагмент с номерами строк, как у /files/read, `line`/`endLine` и `reasons` (indentation с числом пробелов, tabs, trailing_spaces, quotes, line_endings, spaces, line_breaks, text, nothing_similar, line_numbers); фрагмент есть и в message, поэтому его видят клиенты, которые показывают только message. `edit_not_unique` перечисляет строки вхождений, до 20, и общее число. `oldText` с номерами из /files/read проходит, если без них текст встречается ровно один раз: номера снимаются и с newText, а `warnings` об этом говорят. Ошибка правки из нескольких говорит, что ни одна не применена, и что номера строк считаются по тексту после предыдущих правок. Проверено тестами, полной сборкой, смоуками трёх платформ и curl на Paper и Fabric. Вики (API-Files, REST-API) и CHANGELOG.md обновлены. Дальше: minecraft-mcp может показывать `error.edit` в edit_file отдельно, но и сейчас видит фрагмент в message.
<!-- SECTION:FINAL_SUMMARY:END -->
