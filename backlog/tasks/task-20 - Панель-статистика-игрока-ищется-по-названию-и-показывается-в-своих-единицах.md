---
id: TASK-20
title: 'Панель: статистика игрока ищется по названию и показывается в своих единицах'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 27600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Фильтр статистики в `player.tsx` сравнивает запрос с ключом (`minecraft:play_time`), а на экране название «Play time»: «play time» с пробелом ничего не находит. Во время переводятся только ключи на `_time`, поэтому `time_since_death` и `time_since_rest` выводятся тиками, а дистанции (`*_one_cm`) — сантиметрами.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Фильтр находит статистику по видимому названию и по ключу
- [ ] #2 Время, включая time_since_*, показано как время, дистанции — в метрах или километрах
- [ ] #3 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
