---
id: TASK-31
title: 'Токены: время последнего использования'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:46Z'
labels:
  - tokens
  - panel
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 38600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
В `TokenView` нет `lastUsedAt` (`api/Authenticator.kt`), а у аккаунтов `lastLoginAt` есть. Владелец не может понять, какой токен заброшен и его можно отозвать. Владелец решил добавить (2026-12-16).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Токен хранит время последнего использования без записи в базу на каждый запрос
- [ ] #2 GET /tokens отдаёт lastUsedAt, панель показывает его
- [ ] #3 openapi.json, ParityTest, minecraft-mcp, вики и CHANGELOG.md обновлены
<!-- AC:END -->
