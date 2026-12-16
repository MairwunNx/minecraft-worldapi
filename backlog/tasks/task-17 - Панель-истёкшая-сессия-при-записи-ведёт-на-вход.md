---
id: TASK-17
title: 'Панель: истёкшая сессия при записи ведёт на вход'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 24600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`main.tsx` ловит 401 через `MutationCache`, но `useMutation` в панели нет: все записи — обычные async-функции (`player.tsx`, `overview.tsx`, `tokens.tsx` и другие). Если сессия истекла, клик по «Бан» показывает тост с ошибкой, а на вход перекидывает только следующий фоновый запрос.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Ответ 401 на любую запись ведёт на страницу входа и после входа возвращает на ту же страницу
- [ ] #2 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
