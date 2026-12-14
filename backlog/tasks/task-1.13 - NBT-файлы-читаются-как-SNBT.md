---
id: TASK-1.13
title: NBT-файлы читаются как SNBT
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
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
- [ ] #1 level.dat и playerdata читаются как SNBT с offset, limit и grep
- [ ] #2 playerdata без players:private не читается
- [ ] #3 Тесты, вики и CHANGELOG.md обновлены
<!-- AC:END -->
