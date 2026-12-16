---
id: TASK-24
title: 'Панель: все конфиги плагина, а не первые 8'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:45Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 31600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`plugins.tsx` показывает `slice(0, 8)` конфигов плагина без «ещё N». У больших плагинов (LuckPerms, EssentialsX) часть файлов не видна.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Видны все конфиги плагина или первые с кнопкой показать остальные
- [ ] #2 Проверено в браузере на 1366 и 360 px без ошибок консоли и CSP; тексты в en.json; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
