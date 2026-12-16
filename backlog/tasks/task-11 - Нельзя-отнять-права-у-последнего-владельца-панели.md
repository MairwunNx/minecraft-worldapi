---
id: TASK-11
title: Нельзя отнять права у последнего владельца панели
status: To Do
assignee: []
created_date: '2026-12-16T17:25:42Z'
labels:
  - security
  - panel
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 18600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`PATCH /accounts/{name}` (`ManageRoutes.kt`) не проверяет, остаётся ли после изменения хоть один аккаунт с полными правами, и разрешает понизить себя. Код сброса из игры сохраняет текущие группы аккаунта (`WorldApiPlugin.kt`), так что так права не вернуть. То же касается удаления последнего такого аккаунта.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Изменение или удаление, после которого не остаётся аккаунта с группой owner, отвечает 409 с понятной ошибкой
- [ ] #2 Панель показывает эту ошибку
- [ ] #3 Тест покрывает оба случая
- [ ] #4 CHANGELOG.md обновлён
<!-- AC:END -->
