---
id: TASK-30
title: Загрузка папки целиком
status: To Do
assignee: []
created_date: '2026-12-16T17:25:46Z'
labels:
  - panel
  - files
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 37600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец (2026-12-16): не хватает загрузки директории. `POST /files/upload` принимает файл как есть или zip, который распаковывает в папку, но панель загружает только отдельные файлы. Способ (zip в браузере или файлы по одному с путями) выбрать при работе.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 В файловом менеджере можно выбрать папку или перетащить её, и она появляется на сервере с вложенными папками
- [ ] #2 Правила записи (files:write, host:execute для программ, скрытые пути) действуют на каждый файл; отказ по одному файлу понятно показан
- [ ] #3 Прогресс загрузки виден
- [ ] #4 Вики (Admin-panel, API-Files при изменении API) и CHANGELOG.md обновлены
- [ ] #5 Проверено в браузере без ошибок консоли и CSP
<!-- AC:END -->
