---
id: TASK-12
title: 'Недоступная база: очередь записей с пределом и понятная ошибка'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:43Z'
labels:
  - server
  - store
milestone: m-1
dependencies: []
priority: high
type: bug
ordinal: 19600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Очередь записей `Store` (`store/Store.kt`, `newSingleThreadExecutor`) не ограничена. Если PostgreSQL или MySQL недоступна, каждая запись ждёт тайм-аут Hikari (30 с), очередь растёт, а чтения ждут `lastWrite`. В итоге зависают API и панель. Ошибки записи идут только в `System.err`. Владелец (2026-12-16): исправить, а владельцу сервера как минимум показывать читаемую ошибку в консоли и в логах.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Очередь записей ограничена; при переполнении WorldAPI отбрасывает события истории, а не вешает API (аудит при этом не теряется молча)
- [ ] #2 Пока база недоступна, чтения отвечают быстро ошибкой, а не ждут тайм-аутов
- [ ] #3 В консоли и latest.log одна читаемая строка: что с базой, адрес без пароля, что сделать; повтор не чаще раза в минуту; строка о восстановлении
- [ ] #4 Состояние базы видно в GET /server или в отчёте о загрузке
- [ ] #5 Проверено с остановленным PostgreSQL через WORLDAPI_TEST_DATABASES или Docker; CHANGELOG.md обновлён
<!-- AC:END -->
