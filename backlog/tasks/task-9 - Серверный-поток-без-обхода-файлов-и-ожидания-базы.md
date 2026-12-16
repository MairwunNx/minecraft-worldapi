---
id: TASK-9
title: 'Серверный поток: без обхода файлов и ожидания базы'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:42Z'
labels:
  - server
  - performance
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 16600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Правило проекта: IO, база и сеть никогда не идут на серверном потоке. Нарушения, найденные 2026-12-16:
- `GET /server/plugins` обходит папки плагинов (`walkTopDown().maxDepth(3)`, `canonicalFile`) внутри `main {}` (`ServerRoutes.kt`). На папке BlueMap с тысячами тайлов тик подвисает на каждом запросе.
- Меню `/worldapi` и `/worldapi admin` (`WorldApiPlugin.kt`) ждут базу через `runBlocking` на серверном потоке, а чтение ждёт все записи в очереди.

Владелец решил: `server.offlinePlayers` вне серверного потока не трогать, Paper это допускает. Отдельно проверить `server.onlinePlayers` в асинхронном `onChat` (`Listeners.kt`): может ли перебор упасть с `ConcurrentModificationException`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 GET /server/plugins обходит файлы вне серверного потока
- [ ] #2 /worldapi и /worldapi admin не блокируют тик ожиданием базы
- [ ] #3 Перебор onlinePlayers в onChat проверен и при необходимости заменён на безопасный
- [ ] #4 Проверено на локальном Paper
<!-- AC:END -->
