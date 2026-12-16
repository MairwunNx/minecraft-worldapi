---
id: TASK-5
title: 'Панель: подробности бана и бан на срок'
status: To Do
assignee: []
created_date: '2026-12-16T16:41:17Z'
updated_date: '2026-12-16T17:06:18Z'
labels:
  - panel
  - moderation
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 12600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Панель показывает у игрока только бейдж «Banned» (`player.banned` в `admin/src/pages/player.tsx`). Модератор не видит, за что, когда, кем и до какого времени игрок забанен, и идёт за этим в консоль или в banned-players.json. Владелец хочет видеть это в панели (2026-12-16): по клику на бейдж или на странице игрока — где удобнее, решить при работе.

Данные уже есть: `GET /server/bans` отдаёт `BanView` с `reason`, `source`, `created` и `expires` и требует `players:moderate`. Клиенты без этого права видят только бейдж, как сейчас.

Владелец также хочет банить на срок из панели (2026-12-16). API это уже умеет: `BanRequest.durationSeconds` в `PATCH /server/bans`, но в диалоге бана сейчас только поле причины.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 У забаненного игрока панель показывает причину, кто забанил, когда и до какого времени (или что бан бессрочный)
- [ ] #2 Детали открываются по клику на бейдж «Banned» или видны на странице игрока
- [ ] #3 Без players:moderate панель не запрашивает /server/bans и показывает только бейдж
- [ ] #4 Пустые поля (нет причины, нет автора) показаны понятно, а не пустой строкой
- [ ] #5 Все тексты в en.json; проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; вики Admin-panel и CHANGELOG.md обновлены
- [ ] #6 Диалог бана предлагает срок (бессрочно или выбранный срок) и передаёт его как durationSeconds; срок видно в деталях бана
<!-- AC:END -->
