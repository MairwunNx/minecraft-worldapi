---
id: TASK-46
title: 'Моды: GET chunks/{x}/{z} не загружает выгруженный чанк'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - mods
  - world
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 53600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`modcore/.../BlockRoutes.kt`: `chunkLoaded` и `getChunk` выполняются в двух разных `main {}`. Если чанк выгрузится между ними, `getChunk` синхронно загрузит или сгенерирует его на серверном потоке.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Проверка и чтение чанка идут в одном вызове на серверном потоке
<!-- AC:END -->
