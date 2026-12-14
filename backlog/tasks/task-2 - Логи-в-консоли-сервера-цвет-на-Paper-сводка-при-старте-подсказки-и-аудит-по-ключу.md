---
id: TASK-2
title: >-
  Логи в консоли сервера: цвет на Paper, сводка при старте, подсказки и аудит по
  ключу
status: To Do
assignee: []
created_date: '2026-12-14T21:49:54Z'
labels:
  - logs
  - server
milestone: m-1
dependencies: []
priority: medium
type: feature
ordinal: 4600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец хочет, чтобы строки WorldAPI в консоли Minecraft были красивыми, заметными и полезными. Сейчас около 50 одноцветных строк через java.util.logging (24 info, 18 warning, 6 severe): адрес API, база, Plan, расширения и токены идут россыпью, и предупреждения о безопасности тонут среди них. Каждая запись через API печатает строку `audit: …`, хотя аудит и так лежит в базе и на странице Audit log. Часть ошибок не говорит, где проблема и что сделать.

Решения владельца (2026-12-14):
- **Цвет на Paper — через ComponentLogger из Adventure.** Адреса, имена и числа выделены, в консоли получается ANSI, а Paper сам пишет в latest.log чистый текст. На Fabric и NeoForge строки без цвета: ANSI протёк бы в latest.log.
- **Сводка при старте** одним блоком вместо россыпи строк: версия и платформа, адрес API и ссылка на панель (с `panel.publicUrl`, если он задан), база, сколько расширений подключилось. Предупреждения, которые нельзя пропустить: HTTP наружу без HTTPS (Exposure), включены `shell.enabled` или `scripts.enabled`.
- **Подсказка в каждой ошибке и предупреждении:** что сломалось, где (файл, а для config.yml — строка и колонка) и что сделать.
- **Аудит в консоли — по ключу `logging.audit`**, по умолчанию выключен.

Токены в логи не попадают никогда, в том числе в сводку.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 На Paper адреса, имена и числа в строках WorldAPI выделены цветом через ComponentLogger, а latest.log содержит тот же текст без ANSI
- [ ] #2 На Fabric и NeoForge строки WorldAPI без ANSI в консоли и в latest.log
- [ ] #3 При старте WorldAPI печатает одну сводку: версия и платформа, адрес API, ссылка на панель, база, число расширений
- [ ] #4 Сводка предупреждает о HTTP наружу без HTTPS и о включённых shell.enabled и scripts.enabled, и ни одна строка не содержит токен
- [ ] #5 Каждая ошибка и каждое предупреждение WorldAPI называют, что сломалось, где (для config.yml — строку и колонку) и что сделать
- [ ] #6 logging.audit в config.yml (по умолчанию false) включает строки аудита в консоли; аудит в базе пишется всегда; ключ есть в shipped config.yml и вики Configuration
- [ ] #7 Проверено на локальных Paper, Fabric и NeoForge; вики (Configuration, Monitoring или Installation) и CHANGELOG.md обновлены
<!-- AC:END -->
