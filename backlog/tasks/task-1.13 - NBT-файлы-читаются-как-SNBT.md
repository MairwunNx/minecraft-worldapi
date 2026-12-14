---
id: TASK-1.13
title: NBT-файлы читаются как SNBT
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T20:09:23Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.1
parent_task_id: TASK-1
priority: low
type: feature
ordinal: 2300
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец допускает, что агент захочет прочитать мир. Бинарные `level.dat`, `playerdata/*.dat` и структуры `.nbt` модели бесполезны, а их SNBT она понимает. `stats/Nbt.kt` уже читает NBT.

## Что сделать

- **`/files/read` для `.dat`, `.dat_old` и `.nbt`** (в gzip или без) отдаёт SNBT с отступами построчно. `offset`, `limit`, `grep` и `tail` работают как у текста. sha256 — исходного файла. Ответ помечает, что это SNBT (`format: "snbt"`).
- **Только чтение.** Запись NBT — вне задачи. `region/*.mca` остаются бинарными, их скачивают.
- **Приватность:** `playerdata/`, `advancements/` и `stats/` мира несут координаты и инвентари. Для них нужен `players:private` вдобавок к `files:read`, как у остальных эндпоинтов игроков. Решить, распространяется ли это на скачивание (TASK-1.9), и записать.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 level.dat и playerdata читаются как SNBT с offset, limit и grep
- [x] #2 playerdata без players:private не читается
- [x] #3 Тесты, вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Snbt (core/files): чтение NBT в gzip или без, с лимитом 16 МиБ распакованного и проверкой длин до выделения памяти; печать SNBT построчно и лениво: корень раскрыт, короткое — в одну строку, длинные массивы переносятся.
2. ServerFiles.read: .dat, .dat_old и .nbt с NUL-байтом идут как SNBT через те же offset, limit, tail и grep; sha256 исходного файла; format: snbt. Не NBT — binary_file, больше лимита — 413 too_large. FileContent.format, writable=false.
3. ServerFiles.playerData: players/ (26.1+), playerdata, advancements и stats рядом с level.dat, в любом регистре, копии мира тоже. FileRoutes: requireAccess, записи и операции требуют players:private; обходы (дерево, поиск, zip) не заходят в эти папки без него. also = players:private у GET /files, /files/read, /files/search, /files/download.
4. Тесты FilesTest и FileRoutesTest, openapi.json, ./gradlew build, живые Paper, Fabric и NeoForge.
5. Вики (API-Files, Tokens-and-permissions, Security), CHANGELOG.md, описание players:private.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Сделано: Snbt.kt в core (чтение NBT с лимитом и проверкой длин, ленивая печать SNBT), ServerFiles.read читает .dat, .dat_old и .nbt как SNBT (format: snbt, sha256 исходного файла, writable: false с подсказкой про PUT /files/upload), ServerFiles.playerData и проверка players:private в FileRoutes.
Решение по скачиванию (TASK-1.9): правило распространяется на всё в /files — чтение, список, поиск, скачивание, запись, перенос и копирование. Иначе zip мира или copy в другую папку обходили бы его. Папка игроков видна в списке своего мира закрытой, поиск и zip мира без players:private её содержимое пропускают. Мир узнаётся по level.dat, поэтому копия мира защищена так же. Текстовые advancements и stats тоже требуют players:private.
Раскладка 26.3 проверена на живых серверах: world/players/data рядом с world/level.dat на Paper, Fabric и NeoForge; измерения в world/dimensions/minecraft/*.
Проверено: FilesTest и FileRoutesTest, WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, paper_smoke, fabric_smoke, neoforge_smoke. На живых Paper, Fabric и NeoForge через curl: level.dat и level.dat_old как SNBT с offset, limit и grep, sha256 совпадает с shasum, data/minecraft/scoreboard.dat читается; токен с files:read получает 403 missing_scope на players/data/*.dat, на список world/players и на скачивание файла игрока, в дереве world видит players закрытой, поиск grep его не находит, zip мира без players/data; админ читает файл игрока как SNBT с grep и получает его в zip.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
/files/read читает NBT-файлы игры (.dat, .dat_old, .nbt, в gzip или без) как SNBT с отступами: offset, limit, tail и grep работают как у текста, sha256 — исходного файла, ответ помечен format: snbt и только для чтения. Короткие составные теги и списки остаются в одной строке, поэтому grep находит предмет вместе со слотом и количеством. Файл больше 16 МиБ распакованного отвечает 413, не NBT — binary_file. Файлы игроков мира (players/ рядом с level.dat, а в старых мирах playerdata, advancements и stats) требуют players:private для любого действия в /files, включая скачивание и копирование; zip и поиск по миру без этого права их пропускают. Проверено тестами, сборкой и на живых Paper, Fabric и NeoForge. Вики (API-Files, Tokens-and-permissions, Security) и CHANGELOG.md обновлены. Дальше: инструменты в minecraft-mcp могут показать format.
<!-- SECTION:FINAL_SUMMARY:END -->
