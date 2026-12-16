---
id: TASK-6
title: 'Панель: убрать индикатор соединения и улучшить графики'
status: To Do
assignee: []
created_date: '2026-12-16T16:41:17Z'
labels:
  - panel
milestone: m-1
dependencies: []
priority: medium
type: enhancement
ordinal: 13600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец считает индикатор соединения в панели бесполезным и хочет его убрать (2026-12-16), а графики — улучшить.

Индикатор — `LiveBadge` в `admin/src/components/common.tsx` (тексты `live.*` в `en.json`). С коммита 8680409 он скрыт, пока WebSocket открыт, и появляется на Overview, Chat и Console только при «Connecting…», «Offline» или паузе Console. Владелец решил убрать его совсем.

Графики — `LiveChart` и `Meter` в `admin/src/components/charts.tsx` (Recharts), на Overview: TPS, MSPT, heap, CPU. Что именно в них плохо, владелец не уточнил: прежде чем браться, покажите ему текущий вид (скриншоты на 1366 и 360 px) и согласуйте, что меняется.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Индикатор соединения (LiveBadge) не показывается ни на одной странице, его код и тексты live.* удалены
- [ ] #2 Пауза в Console по-прежнему видна, без индикатора
- [ ] #3 Графики Overview изменены так, как согласовано с владельцем
- [ ] #4 Графики читаются в светлой и тёмной теме, на 1366 и 360 px ничего не прокручивается вбок
- [ ] #5 Проверено в браузере без ошибок консоли и CSP; вики Admin-panel и CHANGELOG.md обновлены
<!-- AC:END -->
