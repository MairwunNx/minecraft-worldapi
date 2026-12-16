---
id: TASK-36
title: 'Значки: пауза перед повтором загрузки после ошибки'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:47Z'
labels:
  - panel
  - server
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 43600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`admin/Icons.kt`: `icon()` вызывает `start()`, а тот разрешает переход `FAILED → LOADING`. На сервере без доступа к Mojang каждый запрос значка снова начинает загрузку клиента и пишет предупреждение в лог, пока панель открыта.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 После ошибки следующая попытка не раньше чем через несколько минут
- [ ] #2 Предупреждение в логе не повторяется на каждый значок
<!-- AC:END -->
