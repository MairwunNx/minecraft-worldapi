---
id: TASK-43
title: 'Моды: причина у player.kick и world.lightning'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - mods
  - events
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 50600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
На модах `cause` у `player.kick` и `world.lightning` всегда `unknown` (`ModEvents.kt`), а на Paper это `kick_command`, `banned`, `timeout`, `idling` и другие. Для кика причину можно вывести из ключа перевода `DisconnectionDetails.reason`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 На модах player.kick даёт те же значения cause, что Paper, для бана, тайм-аута, простоя, повторного входа и команды
- [ ] #2 world.lightning даёт причину, где игра её знает
<!-- AC:END -->
