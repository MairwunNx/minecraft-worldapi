---
id: TASK-4.2
title: Проверка новой версии и предупреждение в консоли
status: To Do
assignee: []
created_date: '2026-12-14T22:07:19Z'
updated_date: '2026-12-14T22:11:54Z'
labels:
  - server
milestone: m-2
dependencies:
  - TASK-4.1
parent_task_id: TASK-4
priority: medium
type: feature
ordinal: 8600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Ядро проверки, общее для Paper и модов: какая версия последняя, что она приносит и где её скачать. Чат, консоль и панель берут данные отсюда. Проверка ходит в сеть, поэтому её должно быть можно выключить в config.yml. Сервер без GitHub должен уметь читать файл с зеркала.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Ключи updates.check (по умолчанию true) и updates.url в config.yml; updates.check: false никуда не ходит
- [ ] #2 Проверка идёт через 10 секунд после старта и раз в 12 часов, вне потока сервера; сбой сети оставляет прошлый ответ и не пишет ничего громче fine
- [ ] #3 Новая версия даёт одно предупреждение в консоли на версию: номер, текущая версия, пункты и прямая ссылка на jar своей платформы в GitHub-релизе
- [ ] #4 Dev-сборка и одиночный мир не проверяют обновления
- [ ] #5 Эндпоинт (или поле GET /server) отдаёт последнюю версию, её пункты и прямую ссылку на jar своей платформы в GitHub-релизе только с правом, которое по умолчанию есть лишь у admin и owner (например, server:control); viewer, moderator и анонимные клиенты её не получают; docs/openapi.json и ParityTest обновлены
- [ ] #6 Тесты в core на сравнение версий, разбор whats-new.json, сбой сети и выключенную проверку
<!-- AC:END -->
