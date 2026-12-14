---
id: TASK-1.8
title: Перемещение, копирование, переименование, удаление и папки
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T18:35:50Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.1
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1800
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сейчас нельзя ни удалить, ни переместить, ни переименовать файл. Нельзя и создать файл в несуществующей папке (`folder_not_found`). Частый случай: «удали config.yml, пусть плагин создаст заново». Владелец хочет переименование и перемещение.

## Что сделать

- **`POST /files/operations`:** `operations: [{op: "move" | "copy" | "delete" | "mkdir", path, to?, overwrite?, recursive?}]`, до 50 операций. Они идут по порядку, первая ошибка останавливает остальные. Ответ говорит, что выполнено, что упало и с какой ошибкой, что не запускалось (как `inOrder` в minecraft-mcp). Переименование — это move в той же папке. Один эндпоинт вместо четырёх: меньше схемы и один вызов из MCP.
- **Права:** `files:write`. Обе стороны проходят `resolve(WRITE)`. Закрытые пути, `files.hidden` и `logs/` трогать нельзя. Программы — с `host:execute` (TASK-1.1), `ops.json` и `permissions.yml` — с `server:console`.
- **delete:** папка — только с `recursive: true`. Текстовый файл до `limits.maxBackupBytes` перед удалением уходит в бэкапы, как перед записью. Папки и бинарные файлы удаляются окончательно, и ответ это говорит.
- **Защита от ошибки:** нельзя удалить или переместить корень сервера, папку загруженного мира, `session.lock` и папки `plugins/` и `mods/` целиком. Ответ — `in_use` с причиной. Точный список уточнить при реализации и записать в вики.
- **mkdir** создаёт всю цепочку папок. `/files/write` и `/files/upload` получают `createFolders: true` вместо ошибки `folder_not_found`.
- **copy папки** рекурсивно, с лимитом `limits.maxCopyBytes` (1 ГиБ). Сверх — `too_large` до начала копирования.
- **Ответ** каждой операции несёт `apply` из TASK-1.7, когда это файлы плагина, мода или датапака.
- **Аудит:** строка на операцию с путями.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 move, copy, delete и mkdir работают пакетом по порядку и останавливаются на первой ошибке с отчётом по каждой операции
- [x] #2 Переименование файла и папки работает как move в той же папке
- [x] #3 Удаление папки без recursive отклоняется, удалённый текстовый файл попадает в бэкапы
- [x] #4 Корень, загруженный мир, session.lock, plugins/ и mods/ целиком защищены ответом in_use
- [x] #5 Программы без host:execute и закрытые пути отклоняются, аудит пишет каждую операцию
- [x] #6 createFolders в /files/write создаёт папки, тесты, вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. limits.maxBackupBytes (8 МиБ) и limits.maxCopyBytes (1 ГиБ) в WorldApiConfig и config.yml.
2. WorldApi.worldFolders(): папки загруженных миров (Paper — server.worlds, моды — корень сохранения и папки измерений), на потоке сервера.
3. ServerFiles: mkdir, delete, move, copy под одним замком. Обход дерева без перехода по ссылкам: закрытое (denied, files.hidden), logs/ и файлы сервера внутри дерева отклоняют операцию; программа внутри требует host:execute (колбэк); copy не копирует ссылки. Защита in_use: корень, загруженные миры и папки над ними, session.lock, plugins/, mods/, config/, libraries/. Списки сервера (ops.json и др.) не удаляются и не перемещаются. Текст до maxBackupBytes уходит в бэкапы перед delete и перед заменой при overwrite. copy и межтомный move — через временную папку рядом и перенос, сверх maxCopyBytes — too_large до начала.
4. POST /files/operations в FileRoutes (core, значит и в модах): до 50 операций по порядку, первая ошибка останавливает; ошибка первой операции — ошибка вызова, как inOrder в minecraft-mcp; иначе ran/failed/notRun. ops.json и permissions.yml — server:console, источник copy читается с правом чтения (logs:read для logs/). apply по пути назначения. Аудит — строка на операцию (ApiCall.audits).
5. createFolders в /files/write: создаёт цепочку папок, каждая проверяется как запись; dryRun ничего не создаёт.
6. Тесты FilesTest и FileRoutesTest, WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build.
7. Проверка на локальном Paper, Fabric и NeoForge: in_use для мира, move/copy/delete/mkdir, аудит.
8. Вики API-Files и Configuration, CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Сделано: ServerFiles.mkdir/delete/move/copy (core, значит и моды), POST /files/operations в FileRoutes, createFolders в /files/write, limits.maxBackupBytes (8 МиБ) и limits.maxCopyBytes (1 ГиБ), WorldApi.worldFolders() на Paper (server.worlds) и модах (корень сохранения и папки измерений).
Решения: первая упавшая операция — ошибка всего вызова, как inOrder в minecraft-mcp; дальше 200 с ran/failed/notRun. in_use: корень, загруженный мир и папки над ним (на Paper 26.3 миры лежат в world/dimensions/minecraft/*), session.lock, plugins/, mods/, config/, libraries/ целиком. Папка с закрытым внутри (files.hidden, папка WorldAPI, ссылка наружу) отклоняется целиком file_denied. copy не копирует ссылки (link_not_copied), делает копию рядом во временной папке и переносит. Источник copy проверяется на чтение (logs/ — logs:read). ops.json, whitelist.json и banned-*.json не удаляются и не перемещаются: сервер держит их в памяти. Переименование только регистра работает через временное имя, иначе Java считает перенос выполненным. Аудит: ApiCall.audits, строка на операцию.
Проверено: FilesTest и FileRoutesTest, ./gradlew build, paper_smoke, fabric_smoke и neoforge_smoke; на живых Paper, Fabric и NeoForge: in_use для мира, измерений, session.lock, plugins/mods/config, file_denied для данных WorldAPI, пакет с остановкой и аудит по строке, apply (plan reload на Paper, restart для config/ на модах), createFolders.
По ходу найдено и исправлено отдельным коммитом: на NeoForge любая ошибка API отвечала 500 (StatusPages рендерил лямбду через перемещённый kotlin-reflect).

Решение владельца (2026-12-14): список in_use остаётся с config/ и libraries/ сверх задачи. Инструмент для операций в minecraft-mcp делает задача парного эпика.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
POST /files/operations выполняет до 50 операций move, copy, delete и mkdir по порядку и останавливается на первой ошибке: ответ перечисляет ran, failed с ошибкой и notRun, а первая упавшая операция — ошибка всего вызова. Текстовые файлы до limits.maxBackupBytes перед удалением или заменой уходят в бэкапы, папки и бинарные удаляются окончательно (permanent). copy берёт папку целиком до limits.maxCopyBytes, атомарно и без ссылок. Корень, загруженные миры и папки над ними, session.lock, plugins/, mods/, config/ и libraries/ целиком защищены ответом in_use. Права как у записи: обе стороны и всё внутри папки должны быть записываемыми, программы требуют host:execute, ops.json и permissions.yml — server:console, списки сервера не трогаются. Каждая операция несёт apply и пишет свою строку в аудит. /files/write получил createFolders. Тесты в FilesTest и FileRoutesTest, проверено на живых Paper, Fabric и NeoForge, вики API-Files и CHANGELOG.md обновлены. Дальше: инструмент в minecraft-mcp и панель (TASK-1.14).
<!-- SECTION:FINAL_SUMMARY:END -->
