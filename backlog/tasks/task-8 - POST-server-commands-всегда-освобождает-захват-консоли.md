---
id: TASK-8
title: POST /server/commands всегда освобождает захват консоли
status: To Do
assignee: []
created_date: '2026-12-16T17:25:42Z'
labels:
  - server
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 15600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`paper/.../routes/ServerRoutes.kt` снимает захват вывода (`release(capture)`) не в `finally`. Если клиент отключился во время ожидания или `main {}` ответил 503 после старта команды, захват остаётся в `captures` навсегда, и `ConsoleLog` перебирает его на каждой строке консоли. Если `dispatchCommand` бросает не `CommandException`, `until` остаётся `Long.MAX_VALUE`, и захват копит строки без предела.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Захват снимается при любом исходе: успех, исключение, отмена корутины, 503
- [ ] #2 У захвата есть предел строк и времени
- [ ] #3 Тест покрывает исключение и отмену
- [ ] #4 Проверено, нет ли того же на модах
<!-- AC:END -->
