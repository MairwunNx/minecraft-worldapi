---
id: TASK-1.1
title: >-
  Доступ к файлам: любой файл на чтение, любой текст на запись, программы — с
  host:execute
status: To Do
assignee: []
created_date: '2026-12-14T16:41:33Z'
labels:
  - files
  - security
milestone: m-0
dependencies: []
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1100
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сейчас `ServerFiles` читает только расширения из `READABLE` и пишет только из `WRITABLE`. Ещё он прячет скрытые файлы, ключи, базы и jar (`SECRET_NAMES`, `SECRET_EXTENSIONS`). Владелец хочет, чтобы агент читал любой файл сервера, мир тоже. На этом стоят все остальные подзадачи эпика.

## Что сделать

- **Чтение:** любой обычный файл. Текстовый (нет NUL в первых 8 КиБ) читается как сейчас. Бинарный `/files/read` отклоняет с `binary_file`: в ответе размер и подсказка скачать файл через `/files/download` (TASK-1.9). NBT как текст — TASK-1.13.
- **Закрытым остаётся:** папка WorldAPI, папка бэкапов, `alsoOwn`, ссылки за пределы папки сервера и `reach` в одиночной игре. Логи — с `logs:read` и только на чтение, как сейчас.
- **Больше не прячутся:** скрытые файлы, ключи, `.env`, базы и jar.
- **Новый ключ config.yml `files.hidden`:** список glob-шаблонов, которые владелец прячет сам, по умолчанию пустой. Для них действуют те же правила, что для папки WorldAPI: нет в списке, нет в поиске, нет на чтение и запись. Glob общий с TASK-1.2: если она ещё не сделана, glob появляется здесь, а она его переиспользует.
- **Запись текста:** любое расширение, кроме программ. `SERVER_OWNED`, списки (`ops.json` и другие идут через сервер) и `server:console` для `ops.json` и `permissions.yml` остаются.
- **Новое разрешение в `Scope.kt`:** `HOST_EXECUTE("host:execute", "Code on the host: shell commands, and writing, moving, or deleting jars and other programs")`. По умолчанию — у группы `owner`. Через `Scope.added` его получают старые конфиги, где `owner` не меняли. У `admin` его нет, как нет `files:write` и `code`. Shipped config.yml совпадает с `defaultGroups` (это проверяет тест).
- **Программы** (jar, class, sh, bat, cmd, ps1, exe, so, dll, dylib, в любом регистре): запись, загрузка, перемещение и удаление требуют `host:execute` вдобавок к `files:write`. Проверка одна, в `ServerFiles` или в маршрутах, чтобы TASK-1.8 и TASK-1.10 её переиспользовали.
- **Описания:** `files:read` — «Server files», `files:write` — «Changing server files», в `Scope` и в панели (`scope-picker`).
- **Moonlands:** проверить в `~/c/personal/minecraft`, у каких токенов есть `files:read`. После задачи они видят больше. Если такой токен у посторонних, сказать владельцу до релиза.
- В CLAUDE.md переписать правило «`/files` never reaches …» под новые границы и упомянуть `host:execute` рядом с правилом про `files:write` и `code`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Любой текстовый файл вне закрытых путей читается через /files/read, бинарный отвечает binary_file с размером и подсказкой про /files/download
- [ ] #2 Папка WorldAPI, бэкапы, ссылки наружу и пути из files.hidden не видны в списке и закрыты для чтения и записи
- [ ] #3 Под logs/ без logs:read ничего не читается, запись в logs/ закрыта для всех
- [ ] #4 Запись .jar и других программ без host:execute отвечает 403 missing_scope, с ним проходит
- [ ] #5 host:execute есть у owner по умолчанию и у старого config.yml со стандартной группой owner, у admin нет, тест сверяет shipped config.yml
- [ ] #6 FilesTest покрывает новые правила, ./gradlew build зелёный
- [ ] #7 Вики (Files API, Tokens and permissions, Configuration, Security), CLAUDE.md и CHANGELOG.md под 4.8.0 обновлены
<!-- AC:END -->
