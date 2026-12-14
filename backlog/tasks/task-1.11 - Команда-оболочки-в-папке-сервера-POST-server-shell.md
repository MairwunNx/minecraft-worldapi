---
id: TASK-1.11
title: 'Команда оболочки в папке сервера: POST /server/shell'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T19:35:23Z'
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
- [x] #1 POST /server/shell выполняет команду в папке сервера на Unix и Windows и возвращает код выхода и вывод
- [x] #2 Таймаут убивает процесс вместе с потомками, вывод больше 64 КиБ обрезается с пометкой
- [x] #3 Без host:execute — 403 missing_scope, с выключенным shell.enabled — 403 shell_disabled
- [x] #4 Токены в выводе вымараны, аудит пишет команду, код и время
- [x] #5 Вики (Server API, Configuration, Security) и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core: класс Shell (core/Shell.kt) — запуск через /bin/sh -c или cmd.exe /d /s /c, stdin закрыт, stdout+stderr вместе, голова и хвост по 32 КиБ, таймаут убивает процесс и потомков, не больше двух команд (иначе 429 shell_busy); вымарывание токенов общей функцией ConsoleLog.
2. config: shell.enabled (false) в WorldApiConfig и в config.yml с объяснением.
3. Маршрут POST /server/shell в core (ShellRoutes.kt, тег Server), host:execute, 403 shell_disabled, cwd через ServerFiles, аудит: вымаранная команда, код, время. Подключить в Routes Paper и модов; в одиночной игре Runtime его не регистрирует.
4. Тесты: Shell (вывод, код, таймаут с потомками, обрезка, вымарывание, лимит) и маршрут (missing_scope, shell_disabled, cwd, аудит).
5. WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, проверка на локальных Paper, Fabric, NeoForge.
6. Вики: API-Server, Configuration, Security; CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Решение владельца (2026-12-14): stdout и stderr идут одним полем output в порядке появления строк (вариант А); отдельные поля не нужны. cwd проверяется через ServerFiles.resolve, как в /files; сама команда может уйти из папки, это не песочница — замки host:execute и shell.enabled.

Проверено: ./gradlew build (все тесты и игровые тесты), ShellTest (7) и ShellRoutesTest (5); локальные Paper 26.3-277, Fabric 0.20.1 и NeoForge 26.3.0.119 с shell.enabled: код выхода и вывод, cwd внутри папки, ../ — invalid_path, plugins/WorldAPI — file_denied, таймаут 1–2 с убивает фоновый sleep, вывод 300 000 байт обрезан до 64 КиБ с пометкой, третья команда — 429 shell_busy, admin без host:execute — missing_scope, выключенный shell — shell_disabled, токены в выводе и в аудите вымараны. Клиентские тесты одиночной игры на обоих загрузчиках проверяют, что /server/shell отвечает 404. Windows (cmd.exe /d /s /c) проверен только по коду: машины с Windows нет.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Добавлен POST /server/shell: команда в папке сервера (/bin/sh -c или cmd.exe /c), stdin закрыт, stdout и stderr одним полем в порядке появления, до 64 КиБ (начало и конец по 32 КиБ), токены вымараны функцией ConsoleLog.clean. Таймаут 1–600 с убивает процесс и потомков; не больше двух команд одновременно (429 shell_busy). Замки: host:execute и shell.enabled (false по умолчанию, только руками на хосте), иначе 403 shell_disabled. cwd проходит через ServerFiles.resolve. Аудит: вымаранная команда, код выхода или таймаут, время. В одиночной игре Runtime не регистрирует маршрут. Обновлены openapi.json, config.yml, CHANGELOG (4.9.0), вики: Server, Configuration, Security. Риск: Windows проверен только по коду.
<!-- SECTION:FINAL_SUMMARY:END -->
