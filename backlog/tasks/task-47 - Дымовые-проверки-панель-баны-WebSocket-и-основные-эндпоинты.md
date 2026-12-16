---
id: TASK-47
title: 'Дымовые проверки: панель, баны, WebSocket и основные эндпоинты'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:49Z'
labels:
  - tests
milestone: m-1
dependencies: []
priority: medium
type: chore
ordinal: 54600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`.claude/scripts/worldapi_checks.py` запускается на трёх платформах, но вызывает только `/server`, `/server/startup`, `/files*` и `/server/shell`. Не проверяется, что `/admin/` отдаётся из jar модов, бан со сроком и снятие бана, снимок WebSocket `/ws`, `/events`, `/players`, `/worlds/{w}`, `/server/commands` на настоящем Paper.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Проверки покрывают перечисленное и проходят на Paper, Fabric и NeoForge
<!-- AC:END -->
