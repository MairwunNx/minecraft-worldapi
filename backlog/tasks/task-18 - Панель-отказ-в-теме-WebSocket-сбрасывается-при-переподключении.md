---
id: TASK-18
title: 'Панель: отказ в теме WebSocket сбрасывается при переподключении'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 25600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`lib/ws.ts` запоминает `refused` и очищает его только в `close()`. После включения `events.chat` и перезапуска сервера плашка «чат выключен» в `chat.tsx` висит до перезагрузки страницы.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 После переподключения тема подписывается заново, и прежний отказ не показывается
- [ ] #2 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
