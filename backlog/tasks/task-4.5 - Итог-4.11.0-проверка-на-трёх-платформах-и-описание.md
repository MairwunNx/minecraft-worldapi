---
id: TASK-4.5
title: 'Итог 4.11.0: проверка на трёх платформах и описание'
status: To Do
assignee: []
created_date: '2026-12-14T22:07:20Z'
updated_date: '2026-12-15T15:16:20Z'
labels:
  - docs
milestone: m-2
dependencies:
  - TASK-4.3
  - TASK-4.4
  - TASK-4.6
parent_task_id: TASK-4
priority: medium
type: chore
ordinal: 11600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Закрыть эпик: проверить всё на настоящих серверах и описать для владельцев серверов. Релиз запускает только владелец.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Smoke-скрипты трёх платформ проходят, worldapi_checks.py проверяет ответ о новой версии на подменённом updates.url
- [ ] #2 На локальном Paper с подменённым updates.url оператор получает сообщение в чате, консоль — предупреждение, а панель показывает плашку
- [ ] #3 CHANGELOG.md, whats-new/en.md, вики (Configuration, Admin panel, Installation) и README описывают проверку и как её выключить
<!-- AC:END -->
