---
id: TASK-27
title: 'Панель: Java-скрипты'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:45Z'
labels:
  - panel
  - scripts
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 34600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Панель не использует ни один `/scripts*`. Владелец с правом `code` не видит и не может выгрузить скрипты, которые загрузил ИИ-агент. Владелец решил добавить (2026-12-16).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Список скриптов с состоянием и логами
- [ ] #2 Загрузка, запуск и выгрузка скрипта с подтверждением
- [ ] #3 Страница видна только с правом code; если scripts.enabled выключен, она так и говорит
- [ ] #4 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
