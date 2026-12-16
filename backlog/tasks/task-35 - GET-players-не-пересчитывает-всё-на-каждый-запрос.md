---
id: TASK-35
title: GET /players не пересчитывает всё на каждый запрос
status: To Do
assignee: []
created_date: '2026-12-16T17:25:47Z'
labels:
  - server
  - performance
milestone: m-1
dependencies: []
priority: low
type: enhancement
ordinal: 42600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`PlayerRoutes.kt` на каждый запрос читает список `playerdata` и вызывает `statistics.everyone` по всем файлам статистики (с кэшем по mtime), а фильтр и страницы считаются в памяти даже при `limit=10`. На сервере с тысячами игроков и анонимным доступом это заметно.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Сводка игроков кэшируется на несколько секунд и не пересчитывается на каждый запрос
- [ ] #2 Новый игрок появляется в списке без заметной задержки
<!-- AC:END -->
