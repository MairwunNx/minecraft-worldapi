---
id: TASK-39
title: Лимитер запросов не обходит всю карту на каждый запрос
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
ordinal: 46600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`api/RateLimiter.kt`: когда записей больше 10 000 и все активны последние 10 минут, `evictIdle` проходит всю карту на каждый запрос. Это бьёт при наплыве анонимных клиентов с разных адресов.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Вытеснение работает за постоянное время на запрос при любом числе адресов
- [ ] #2 Тест на переполнение
<!-- AC:END -->
