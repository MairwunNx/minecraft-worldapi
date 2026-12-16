---
id: TASK-7
title: Команды входа не попадают в player.command с паролями
status: To Do
assignee: []
created_date: '2026-12-16T17:25:42Z'
labels:
  - security
  - events
milestone: m-1
dependencies: []
priority: high
type: bug
ordinal: 14600
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Тема `player.command` публикует любую команду игрока (`paper/.../events/Listeners.kt`, `onCommand`), и `/login <пароль>`, `/register`, `/changepassword` плагинов вроде AuthMe уходят в открытом виде. Тему получают клиенты с `logs:read`, в том числе токен `monitoring` на Moonlands, и вебхуки с этим правом. AuthMe прячет эти строки из консоли, а WorldAPI их выдаёт. Нашлось при исследовании 2026-12-16.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Аргументы команд из нового ключа config.yml (по умолчанию login, l, log, register, reg, changepassword, changepw и подобные) не попадают ни в события, ни в историю, ни в вебхуки
- [ ] #2 Ключ есть в shipped config.yml и на вики Configuration, тест проверяет скрытие
- [ ] #3 То же правило действует на Fabric и NeoForge
- [ ] #4 CHANGELOG.md обновлён
<!-- AC:END -->
