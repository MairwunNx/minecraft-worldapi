---
id: TASK-45
title: /worldapi token create и /worldapi mcp проверяют группу одинаково
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - tokens
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 52600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`token create` требует группу из `auth.groups`, а `mcp` принимает любую группу или право через `resolver.contains` (`modcore/WorldApiCommand.kt`). Одна операция проверяется по разным правилам. Проверить и на Paper.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Обе команды принимают одно и то же на всех платформах
- [ ] #2 Тест
<!-- AC:END -->
