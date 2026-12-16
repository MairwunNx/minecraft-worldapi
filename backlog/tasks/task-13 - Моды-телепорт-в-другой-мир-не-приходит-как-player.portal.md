---
id: TASK-13
title: 'Моды: телепорт в другой мир не приходит как player.portal'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:43Z'
labels:
  - mods
  - events
milestone: m-1
dependencies: []
priority: medium
type: bug
ordinal: 20600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`modcore/.../events/ModEvents.kt` публикует `player.portal`, если есть `origin`, а `origin` берётся из `ModSampler.lastPositions`, который обновляется каждый тик у всех игроков. Поэтому `/tp`, `/execute in … run tp` и `POST /players/{p}/teleport` в другой мир клиенты видят как проход через портал. На Paper `PlayerPortalEvent` срабатывает только у порталов. Комментарий в коде говорит, что команды исключены, но проверки нет.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Смена мира командой или через API на Fabric и NeoForge не публикует player.portal
- [ ] #2 Проход через портал по-прежнему публикует player.portal с тем же набором полей, что на Paper
- [ ] #3 Гейм-тест покрывает оба случая
<!-- AC:END -->
