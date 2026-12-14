---
id: TASK-1.1
title: >-
  Доступ к файлам: любой файл на чтение, любой текст на запись, программы — с
  host:execute
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:33Z'
updated_date: '2026-12-14T17:00:31Z'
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
- [x] #1 Любой текстовый файл вне закрытых путей читается через /files/read, бинарный отвечает binary_file с размером и подсказкой про /files/download
- [x] #2 Папка WorldAPI, бэкапы, ссылки наружу и пути из files.hidden не видны в списке и закрыты для чтения и записи
- [x] #3 Под logs/ без logs:read ничего не читается, запись в logs/ закрыта для всех
- [x] #4 Запись .jar и других программ без host:execute отвечает 403 missing_scope, с ним проходит
- [x] #5 host:execute есть у owner по умолчанию и у старого config.yml со стандартной группой owner, у admin нет, тест сверяет shipped config.yml
- [x] #6 FilesTest покрывает новые правила, ./gradlew build зелёный
- [x] #7 Вики (Files API, Tokens and permissions, Configuration, Security), CLAUDE.md и CHANGELOG.md под 4.8.0 обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core/files/Glob.kt: glob для files.hidden (*, **, ?, без регистра; шаблон без / ловит имя на любой глубине, совпадение папки закрывает её содержимое) — TASK-1.2 возьмёт его же.
2. WorldApiConfig: секция files.hidden (по умолчанию пусто) и в shipped config.yml; ServerFiles берёт список через supplier, на Paper и модах.
3. ServerFiles: denied = папка WorldAPI, бэкапы, alsoOwn, reach, files.hidden; без скрытых файлов, ключей, баз и jar. Чтение — любой файл, бинарный отвечает binary_file с размером и подсказкой про /files/download. Запись — любое расширение, кроме logs/ и SERVER_OWNED. program(path) для jar, class, sh, bat, cmd, ps1, exe, so, dll, dylib; isConfig для /server/configs.
4. Scope: HOST_EXECUTE после CODE, admin без него, Scope.added для owner; upgrade сверяет с поставкой без всех более поздних добавлений, чтобы конфиг 4.2 получил и webhooks:manage, и host:execute. Новые описания files:read и files:write.
5. FileRoutes: общая проверка requireWritable (requireFile WRITE + host:execute для программ), writable в FileContent её учитывает, описания эндпоинтов.
6. Панель (session.ts, en.json), меню токенов, config.yml-комментарии.
7. Тесты: FilesTest, AuthTest, ConfigTest; WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, smoke Paper.
8. CLAUDE.md, CHANGELOG 4.8.0, вики (API-Files, Tokens-and-permissions, Configuration, Security), docs/mods.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Glob (core/files/Glob.kt) готов для TASK-1.2: шаблон без / ловит имя на любой глубине, с / — путь от корня, x/** равно x и прячет саму папку.
Scope.upgrade теперь сравнивает группу с поставкой без всех более поздних добавлений, так что owner из 4.2 получает и webhooks:manage, и host:execute.
Gzip читается как текст только для .log.gz, остальные .gz — binary_file. Запись в LOGS/ закрыта в любом регистре.
TestApi в paper/src/test теперь даёт ServerFiles во временной папке (root, own), а не в рабочей.
Проверка: ./gradlew build зелёный (игровые тесты на обоих загрузчиках), paper_smoke OK, живой Paper 26.3-277: jar и level.dat → 400 binary_file с размером, *.secret из files.hidden и plugins/WorldAPI → 403, .sh без host:execute → writable:false и 403 missing_scope, с owner → 200, /auth/me owner содержит host:execute.
Moonlands: в minecraft/config/plugins/WorldAPI/config.yml только токен monitoring (viewer, logs:read, system:read), files:read у него нет. Токены из игры и аккаунты панели лежат на сервере, их не проверял: ssh в этой сессии не разрешён.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
`/files` читает любой файл сервера (бинарный отвечает `binary_file` с размером и подсказкой про `/files/download`) и пишет текст с любым расширением. Закрыты только папка WorldAPI, бэкапы, ссылки наружу, `reach` в одиночной игре и новый `files.hidden` (glob, `Glob.kt`). Новое разрешение `host:execute` (только у owner, через `Scope.added` и у старых конфигов) нужно для записи программ поверх `files:write`, проверка одна — `requireWritable`. Обновлены панель, меню токенов, config.yml, openapi.json, CLAUDE.md, CHANGELOG 4.8.0, docs/mods.md и вики (API-Files, Tokens-and-permissions, Configuration, Security, REST-API). Тесты: FilesTest, новый FileRoutesTest, AuthTest; build, smoke и живой Paper зелёные. Риск: `files:read` теперь видит пароли и ключи других плагинов — у кого он есть на Moonlands вне репозитория, не проверено.
<!-- SECTION:FINAL_SUMMARY:END -->
