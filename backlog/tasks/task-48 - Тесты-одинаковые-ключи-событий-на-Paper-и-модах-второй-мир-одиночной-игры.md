---
id: TASK-48
title: 'Тесты: одинаковые ключи событий на Paper и модах, второй мир одиночной игры'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:49Z'
labels:
  - tests
  - mods
milestone: m-1
dependencies: []
priority: low
type: chore
ordinal: 55600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`ParityTest` сравнивает только OpenAPI. Ключи данных событий у `Listeners` (Paper) и `ModEvents` никто не сверяет: такой тест поймал бы ошибки с `player.portal` и `cause`. Клиентские тесты одиночной игры не проверяют, что расширения и WebSocket отвечают во втором мире (`ExpansionMods.discover` находит расширения один раз за игру).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Тест сверяет ключи данных каждой общей темы между Paper и модами
- [ ] #2 Клиентский тест проверяет расширение и WebSocket во втором мире
<!-- AC:END -->
