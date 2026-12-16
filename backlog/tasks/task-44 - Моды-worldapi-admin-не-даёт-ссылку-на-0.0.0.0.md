---
id: TASK-44
title: 'Моды: /worldapi admin не даёт ссылку на 0.0.0.0'
status: To Do
assignee: []
created_date: '2026-12-16T17:25:48Z'
labels:
  - mods
  - panel
milestone: m-1
dependencies: []
priority: low
type: bug
ordinal: 51600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
`modcore/WorldApiCommand.kt`: если `panel.publicUrl` пуст, адрес собирается из `http.host`, а там по умолчанию `0.0.0.0`. С другой машины такая ссылка не открывается. Paper в этом случае ссылку не даёт и предлагает задать `publicUrl`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 На модах без publicUrl /worldapi admin ведёт себя как на Paper
<!-- AC:END -->
