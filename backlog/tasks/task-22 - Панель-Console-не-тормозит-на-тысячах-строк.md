---
id: TASK-22
title: 'Панель: Console не тормозит на тысячах строк'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
  - logs
  - performance
milestone: m-1
dependencies: []
priority: medium
type: enhancement
ordinal: 29600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`console.tsx` на каждую новую строку копирует массив до 3000 строк, заново фильтрует и рендерит все элементы без виртуализации. Буфер паузы `held` не ограничен. На шумном сервере вкладка тормозит, особенно на телефоне. Делать вместе с TASK-3 или после него: та задача меняет вид строк.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Console рендерит только видимые строки
- [ ] #2 Буфер паузы ограничен, и панель говорит, сколько строк отброшено
- [ ] #3 На потоке 50 строк в секунду страница отзывчива на телефоне
- [ ] #4 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
