---
id: TASK-33
title: 'События модерации: бан, разбан, вайтлист, операторы'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:46Z'
labels:
  - events
  - moderation
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 40600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Бан, разбан, вайтлист и операторы не попадают в события, поэтому вебхук не скажет «X забанил Y на 7 дней за …». Владелец решил добавить (2026-12-16). WorldAPI может публиковать их из своих маршрутов, а на Paper ловить и изменения из игры (`WhitelistStateUpdateEvent`, `WhitelistToggleEvent`, команды бана). Связано с TASK-5: имя того, кто банил.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Новые темы для бана и разбана игрока и IP, вайтлиста и операторов, с кем и кем, причиной и сроком
- [ ] #2 Privacy тем объявлена в Topic.kt, IP-адреса не уходят анонимным клиентам и тем, кому их нельзя
- [ ] #3 События есть на Paper и на модах
- [ ] #4 Вебхуки могут на них подписаться; вики WebSocket и CHANGELOG.md обновлены
<!-- AC:END -->
