---
id: TASK-37
title: Данные вышедших игроков не копятся в памяти
status: To Do
assignee: []
created_date: '2026-12-16T17:25:47Z'
labels:
  - server
  - performance
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 44600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`Listeners.kt`: `lastDamage` не чистится при выходе. `Sampler.kt`: `positions`, `vitals`, `inventories` держат вышедших игроков, пока у темы есть подписчик, а на Moonlands панель открыта постоянно.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 При выходе игрока его записи удаляются из lastDamage и из карт Sampler
- [ ] #2 Проверено, нет ли того же на модах
<!-- AC:END -->
