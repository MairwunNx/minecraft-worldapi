---
id: TASK-4.1
title: '«Что нового» в каждом релизе: whats-new/ и whats-new.json'
status: To Do
assignee: []
created_date: '2026-12-14T22:07:19Z'
updated_date: '2026-12-14T22:11:56Z'
labels:
  - build
milestone: m-2
dependencies: []
parent_task_id: TASK-4
priority: medium
type: feature
ordinal: 7600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Проверке обновлений нужен краткий текст о каждой версии, который помещается в пару строк чата и в плашку панели. CHANGELOG.md пишется для владельцев серверов и слишком длинный для чата. Allay держит отдельные whats-new/*.md и собирает их в whats-new.json. WorldAPI делает так же, а свой CHANGELOG.md оставляет как есть: в нём нет подразделов New, Improved и Fixed.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 В whats-new/en.md (только английский, как игровые тексты WorldAPI) у каждой версии начиная с 4.11.0 есть раздел «## X.Y.Z» с одним–тремя пунктами без Markdown
- [ ] #2 Сборка кладёт whats-new.json во все три jar и падает, если у версии из CHANGELOG.md нет раздела, пунктов больше трёх или в них есть Markdown
- [ ] #3 «Release» прикладывает whats-new.json к релизу под постоянным именем, и releases/latest/download/whats-new.json его отдаёт
- [ ] #4 CLAUDE.md и вики Releasing описывают, как писать whats-new и проверку сборки
<!-- AC:END -->
