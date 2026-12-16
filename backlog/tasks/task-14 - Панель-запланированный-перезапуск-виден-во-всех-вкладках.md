---
id: TASK-14
title: 'Панель: запланированный перезапуск виден во всех вкладках'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:43Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 21600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Ожидание перезапуска или остановки панель держит в локальном кэше (`pages/overview.tsx`, `components/restart-watch.tsx`) и не спрашивает `GET /server/restart` и `GET /server/stop`. После обновления страницы, в другой вкладке, у другого админа и после перезапуска от MCP-агента нет ни плашки с отсчётом, ни кнопки «Отменить».
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Overview показывает перезапуск или остановку, запланированные кем угодно, с отсчётом и отменой
- [ ] #2 RestartWatch следит и за такими перезапусками
- [ ] #3 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
