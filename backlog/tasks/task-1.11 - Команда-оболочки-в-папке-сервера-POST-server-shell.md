---
id: TASK-1.11
title: 'Команда оболочки в папке сервера: POST /server/shell'
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
labels:
  - server
  - security
milestone: m-0
dependencies:
  - TASK-1.1
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 2100
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец хочет, чтобы агент выполнял терминальную команду в корне папки игры: посмотреть место на диске, распаковать архив, запустить скрипт сервера. Это код на хосте, поэтому он заперт двумя замками: разрешением и ключом config.yml.

## Что сделать

- **`POST /server/shell` `{command, timeoutSeconds, cwd?}`:** команда выполняется в папке сервера, `cwd` — подпапка через `resolve`. `timeoutSeconds` 1–600, по умолчанию 60. Unix — `/bin/sh -c`, Windows — `cmd.exe /c`, поле `shell` в ответе говорит, какая оболочка.
- **Ответ:** `exitCode`, `output` (stdout и stderr вместе, по порядку), `durationMs`, `timedOut`, `truncated`. Вывод до 64 КиБ: начало и конец, середина вырезана с пометкой. Токены WorldAPI в выводе вымарываются, как в `ConsoleLog`.
- **Таймаут** убивает процесс и всех потомков (`ProcessHandle.descendants`).
- **Замки:** разрешение `host:execute` (TASK-1.1) и ключ `shell.enabled: false` в config.yml, который меняют только руками на хосте. Выключено — 403 `shell_disabled` с объяснением, как включить. В одиночной игре эндпоинта нет.
- **Не больше двух команд одновременно,** иначе 429.
- **stdin закрыт:** интерактивная команда получает EOF. Окружение наследуется от сервера. В вики предупредить, что команда видит переменные окружения (пароли в Docker env).
- **Аудит:** полный текст команды, код выхода, длительность.
- **Moonlands:** команда идёт внутри контейнера, и это ожидаемо.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 POST /server/shell выполняет команду в папке сервера на Unix и Windows и возвращает код выхода и вывод
- [ ] #2 Таймаут убивает процесс вместе с потомками, вывод больше 64 КиБ обрезается с пометкой
- [ ] #3 Без host:execute — 403 missing_scope, с выключенным shell.enabled — 403 shell_disabled
- [ ] #4 Токены в выводе вымараны, аудит пишет команду, код и время
- [ ] #5 Вики (Server API, Configuration, Security) и CHANGELOG.md обновлены
<!-- AC:END -->
