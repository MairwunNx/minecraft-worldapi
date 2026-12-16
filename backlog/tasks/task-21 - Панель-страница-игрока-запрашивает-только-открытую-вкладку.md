---
id: TASK-21
title: 'Панель: страница игрока запрашивает только открытую вкладку'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
  - performance
milestone: m-1
dependencies: []
priority: low
type: enhancement
ordinal: 28600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`player.tsx` каждые 20 с перезапрашивает `include=effects,deaths,sessions,statistics,inventory,enderchest` при любой открытой вкладке, в том числе у офлайн-игрока, чьи данные не меняются.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Запрос включает только данные открытой вкладки
- [ ] #2 Офлайн-игрок не опрашивается по таймеру
- [ ] #3 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
