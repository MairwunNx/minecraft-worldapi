---
id: TASK-40
title: lastSeen не выдаёт невидимых игроков
status: To Do
assignee: []
created_date: '2026-12-16T17:25:47Z'
labels:
  - privacy
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 47600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Не проверено (2026-12-16): для невидимого игрока `PlayerRoutes.kt` берёт `lastSeen` из `CraftOfflinePlayer`. Если Paper обновляет его при автосохранении, пока игрок онлайн, «был недавно» постоянно сдвигается и выдаёт присутствие клиентам без `players:moderate`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Проверено на настоящем Paper, сдвигается ли lastSeen у онлайн-игрока
- [ ] #2 Если да, клиенты без players:moderate видят lastSeen невидимого игрока на момент его ухода в vanish или входа
<!-- AC:END -->
