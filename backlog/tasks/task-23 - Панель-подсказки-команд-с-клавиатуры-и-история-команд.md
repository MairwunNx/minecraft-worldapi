---
id: TASK-23
title: 'Панель: подсказки команд с клавиатуры и история команд'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:45Z'
labels:
  - panel
  - a11y
milestone: m-1
dependencies: []
priority: low
type: enhancement
ordinal: 30600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
В `console.tsx` стрелки отданы истории, Tab ничего не дополняет, а список подсказок — просто кнопки без `listbox` и `aria-activedescendant`. История команд пропадает при уходе со страницы.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Подсказку можно выбрать с клавиатуры и вставить Tab
- [ ] #2 Список подсказок доступен скринридеру
- [ ] #3 История команд переживает уход со страницы в пределах сессии браузера
- [ ] #4 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
