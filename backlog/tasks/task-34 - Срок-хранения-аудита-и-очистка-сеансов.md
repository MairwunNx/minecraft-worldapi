---
id: TASK-34
title: Срок хранения аудита и очистка сеансов
status: To Do
assignee: []
created_date: '2026-12-16T17:25:46Z'
labels:
  - store
  - config
milestone: m-1
dependencies: []
priority: low
type: feature
ordinal: 41600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
По умолчанию `retentionDays: 0` (`config/WorldApiConfig.kt`), история и аудит хранятся вечно. `History.prune` не трогает таблицу `sessions`. Владелец решил добавить отдельный срок для аудита (2026-12-16).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Отдельный ключ срока хранения аудита в config.yml, shipped config.yml и вики Configuration
- [ ] #2 Очистка удаляет старые записи sessions по сроку истории
- [ ] #3 Тест на очистку; CHANGELOG.md обновлён
<!-- AC:END -->
