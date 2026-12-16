---
id: TASK-32
title: 'Сеансы панели: список и «Выйти везде»'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:46Z'
labels:
  - panel
  - security
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 39600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`admin/Accounts.kt` хранит адрес и User-Agent сеанса, но ни один маршрут их не отдаёт. Сеанс заканчивается только сменой пароля. Владелец решил добавить (2026-12-16).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Аккаунт видит свои сеансы: адрес, браузер, когда начат и когда последний раз использован
- [ ] #2 Можно закрыть один сеанс или все, кроме текущего
- [ ] #3 Владелец закрывает сеансы чужого аккаунта по праву на аккаунты
- [ ] #4 openapi.json, вики и CHANGELOG.md обновлены; проверено в браузере
<!-- AC:END -->
