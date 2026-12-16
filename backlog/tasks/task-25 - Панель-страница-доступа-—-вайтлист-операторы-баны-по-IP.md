---
id: TASK-25
title: 'Панель: страница доступа — вайтлист, операторы, баны по IP'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:45Z'
labels:
  - panel
  - moderation
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 32600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Панель не использует `GET /server/whitelist`, `GET`/`PATCH /server/ops` и `banIps`/`pardonIps` из `PATCH /server/bans`. Вайтлист меняется только кнопкой на странице игрока. Владелец не может включить вайтлист и `enforced`, увидеть список, добавить игрока, который ещё не заходил, забанить IP. Владелец решил добавить (2026-12-16). Список банов игроков пересекается с TASK-5.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Вайтлист: включить, выключить, enforced, список, добавить по имени, убрать
- [ ] #2 Операторы: список, назначить и снять, только с server:console
- [ ] #3 Баны: игроки и IP, забанить и разбанить IP с причиной и сроком
- [ ] #4 Страница и действия скрыты без нужных прав
- [ ] #5 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
