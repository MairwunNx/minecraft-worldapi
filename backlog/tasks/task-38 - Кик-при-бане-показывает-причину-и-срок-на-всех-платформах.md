---
id: TASK-38
title: Кик при бане показывает причину и срок на всех платформах
status: To Do
assignee: []
created_date: '2026-12-16T17:25:47Z'
labels:
  - moderation
  - mods
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 45600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Бан по IP на Paper кикает через `it.kick()` без сообщения о бане (`AccessRoutes.kt`). На модах бан профиля кикает с голым `multiplayer.disconnect.banned`, а бан по IP — с `multiplayer.disconnect.kicked` (в ванилле здесь `ip_banned`). Paper при бане профиля показывает причину и срок.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Забаненный через API игрок видит сообщение о бане с причиной и сроком на Paper, Fabric и NeoForge, и для бана профиля, и для бана IP
<!-- AC:END -->
