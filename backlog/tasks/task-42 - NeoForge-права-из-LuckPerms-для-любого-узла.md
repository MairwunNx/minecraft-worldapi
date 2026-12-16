---
id: TASK-42
title: 'NeoForge: права из LuckPerms для любого узла'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - mods
  - permissions
milestone: m-1
dependencies: []
priority: low
type: feature
ordinal: 49600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`neoforge/.../OnNeoForge.kt` для всего, кроме `worldapi.admin`, возвращает `fallback`, поэтому `GET /players/{p}/permissions?node=…` на NeoForge отвечает «оператор или нет», даже если стоит LuckPerms. На Fabric вопрос идёт через fabric-permissions-api. `effective` на обоих модах всегда `null` (`PlayerDataRoutes.kt`).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 На NeoForge с LuckPerms узел проверяется через LuckPerms или PermissionAPI NeoForge
- [ ] #2 effective заполнено на модах, где это возможно, или вики объясняет, почему нет
<!-- AC:END -->
