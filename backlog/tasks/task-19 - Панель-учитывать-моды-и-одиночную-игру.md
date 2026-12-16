---
id: TASK-19
title: 'Панель: учитывать моды и одиночную игру'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:44Z'
labels:
  - panel
  - mods
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 26600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Панель нигде не читает `platform` и `side` из `GET /server`. На Fabric и NeoForge вкладка называется «Plugins». В одиночной игре оболочка отвечает 404 (`/server/shell` выключен в `modcore/Runtime.kt`), а перезапуск и остановка на Overview — 409 `not_on_integrated`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 На модах вкладка называется Mods
- [ ] #2 В одиночной игре оболочка, перезапуск и остановка скрыты
- [ ] #3 Проверено на Fabric или NeoForge и в одиночной игре
- [ ] #4 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
