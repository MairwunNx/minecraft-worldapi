---
id: TASK-41
title: 'Моды: имена из PATCH /players не переходят в следующий мир'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - mods
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 48600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`modcore/game/Names.kt` — глобальный объект, и очищает его только `ModEvents.left`. `Mod.stop()` обнуляет `runtime` на SERVER_STOPPING, после чего `Hooks.left` выходит раньше, а `Runtime.stop()` `Names` не чистит. Если выход хозяина не дошёл до остановки, его имя в чате и табе останется в следующем мире одиночной игры. Порядок не проверен.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Runtime.stop очищает Names
- [ ] #2 Клиентский тест одиночной игры проверяет, что во втором мире имени нет
<!-- AC:END -->
