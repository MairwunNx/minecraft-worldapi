---
id: TASK-28
title: 'Панель: лента событий сервера'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:45Z'
labels:
  - panel
  - events
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 35600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`GET /events` с фильтрами `type`, `player`, `from`/`to`, `text` панель использует только для чата и смертей. Владелец не может посмотреть входы, выходы, смерти и достижения за период. Владелец решил добавить (2026-12-16); лидерборды не нужны.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Страница событий с фильтрами по типу, игроку, периоду и тексту и листанием
- [ ] #2 Новые события приходят вживую через WebSocket
- [ ] #3 Скрытые события видны только с players:moderate, как в API
- [ ] #4 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
