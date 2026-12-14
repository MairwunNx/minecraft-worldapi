---
id: TASK-1.10
title: 'Загрузка файлов: из тела запроса и по URL'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T19:24:19Z'
labels:
  - files
  - security
milestone: m-0
dependencies:
  - TASK-1.1
  - TASK-1.5
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 2000
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Пример владельца: игрок просит поставить плагин, агент находит его, спрашивает человека и кладёт jar в `plugins/` с заменой старого. Ещё нужно загрузить файл, который агент собрал у себя: датапак, картинку, архив конфигов. Сейчас запись принимает только текст.

## Что сделать

- **`PUT /files/upload?path=…&overwrite=…&expectedSha256=…&extract=…&createFolders=…`:** тело — байты файла (`application/octet-stream`), до `limits.maxUploadBytes` (512 МиБ). Пишется во временный файл рядом и атомарно переносится. Без `overwrite` существующий файл не заменяется: 409 `file_exists`.
- **`extract=true` для zip:** распаковать в папку `path`. Каждый путь внутри проходит те же проверки, что и обычная запись, плюс защита от zip slip. Лимит на распакованный объём и число файлов. Для датапаков и папок конфигов.
- **`POST /files/fetch` `{url, path, overwrite, sha256?, createFolders?}`:** WorldAPI скачивает файл сам, например jar с Modrinth. Только http и https. Адрес проверяет `Addresses.refusal` из вебхуков, чтобы не достать внутренние адреса, и каждый редирект проверяется снова. Лимит размера и времени. Если дан `sha256`, он сверяется. Ответ: путь, размер, sha256, Content-Type источника.
- **Текстовый конфиг** после загрузки проходит проверку синтаксиса TASK-1.5 (с `force`) и `dryRun` TASK-1.4.
- **Права:** `files:write`. Программы, например jar в `plugins/`, — `host:execute`. Ответ несёт `apply` (jar — restart).
- **Старая версия** заменяемого текстового файла уходит в бэкапы, как при записи. Бинарный заменяется без копии (откат не нужен).
- **Аудит:** путь, размер, sha256 и URL для fetch.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 PUT /files/upload кладёт бинарный файл атомарно и не заменяет существующий без overwrite
- [x] #2 extract=true распаковывает zip с проверкой каждого пути и защитой от zip slip
- [x] #3 POST /files/fetch скачивает по https, отказывает во внутренних адресах и в редиректах на них, сверяет sha256
- [x] #4 jar без host:execute не загружается ни upload, ни fetch
- [x] #5 Тесты (zip slip, внутренние адреса, лимиты), вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. DSL: upload(...) — PUT с сырым телом (consumes application/octet-stream), HttpServer не декодирует его, OpenAPI описывает requestBody как binary и ошибки 409/413.
2. limits.maxUploadBytes (512 МиБ), maxExtractBytes (1 ГиБ), maxExtractFiles (20 000) в WorldApiConfig и config.yml.
3. ServerFiles: приём потока во временный файл рядом с целью с подсчётом sha256 и лимитом; place() атомарно переносит бинарный файл; extract() проверяет все записи zip (zip slip, пути, readOnly, программы, списки, конфликты без overwrite, лимиты объёма и числа) до записи, распаковывает в соседнюю временную папку и ставит на место.
4. Текстовая загрузка (без NUL, UTF-8, до limits.maxBackupBytes) идёт через save(): синтаксис с force, dryRun, бэкап старой версии, списки сервера, server:console для ops.json/permissions.yml. Бинарная — без копии.
5. Fetcher в core: только https через Addresses.refusal, редиректы вручную (до 5), каждый проверяется заново; лимит размера (Content-Length и поток) и времени (5 минут); сверка sha256; ответ с Content-Type и конечным URL.
6. PUT /files/upload и POST /files/fetch в FileRoutes: files:write, программы — host:execute, apply, аудит (путь, размер, sha256, URL без query).
7. Тесты: FilesTest (zip slip, лимиты, Fetcher с локальным сервером и редиректом на внутренний адрес), FileRoutesTest (upload, overwrite, jar без host:execute, fetch на внутренний адрес).
8. openapi.json, вики API-Files и Configuration, CHANGELOG.md; проверка на Paper, Fabric, NeoForge.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Сделано: DSL эндпоинтов получил upload() — PUT с сырым телом (Endpoint.consumes), тело читается потоком мимо http.maxBodyBytes, OpenAPI описывает его как binary. ServerFiles: receive (sha256 и лимит на лету), place (атомарный перенос), extract (все записи проверяются до записи: zip slip, абсолютные пути и буквы дисков, readOnly/hidden/папка WorldAPI, программы и server:console через guard, конфликты без overwrite, лимиты файлов и байт, считаемых и при распаковке; распаковка в соседнюю временную папку). Fetcher: только https через Addresses.refusal, до 5 редиректов вручную с проверкой каждого, 5 минут на всё, адрес в аудите и ответах без query и пароля. Текст (UTF-8 без NUL до limits.maxBackupBytes) идёт через save(): синтаксис с force, dryRun, бэкап, списки сервера.
Решения по ходу: fetch только https, как вебхуки (Addresses.refusal), и webhooks.allowPrivateAddresses на него не действует; у fetch нет dryRun; новые limits.maxUploadBytes (512 МиБ), maxExtractBytes (1 ГиБ), maxExtractFiles (20 000). Modrinth публикует SHA-1 и SHA-512, не SHA-256 — вики говорит об этом.
Проверка: тесты FetcherTest, FilesTest, FileRoutesTest; ./gradlew build с игровыми тестами на обоих загрузчиках; живые Paper, Fabric и NeoForge 26.3: загрузка png и jar (apply restart), 409 без overwrite, датапак через extract (apply minecraft:reload), zip slip — 400 без файлов снаружи, fetch на 127.0.0.1 и http — address_refused, имя, резолвящееся в частную сеть, — тоже, загрузка с GitHub через редирект на release-assets — 200.

Решение владельца (2026-12-14): fetch принимает http и https по умолчанию — у локальных серверов нет https. config.yml files.fetch.httpsOnly (выкл.) оставляет только https, files.fetch.privateAddresses (выкл.) пускает к этой машине и локальной сети. Защита от подмены DNS для http: проверка адреса заполняет DNS-кэш JVM (30 с), и соединение сразу после неё идёт на те же адреса. Находка: таймаут подключения (10 с) отвечал fetch_timeout про 300 секунд, теперь это 502 fetch_failed со своим текстом. Проверено на живом Paper: http://info.cern.ch и http://httpforever.com скачиваются, http://127.0.0.1 — address_refused. Вики Reverse-proxy: таблица лимитов тела запроса у nginx, Caddy, Traefik, Apache и Cloudflare и где их менять. Moonlands: client_max_body_size 32m в location /worldapi/.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
PUT /files/upload кладёт файл из тела запроса (до limits.maxUploadBytes, 512 МиБ): текст проходит проверку синтаксиса, dryRun и бэкап как /files/write, бинарный файл пишется рядом и атомарно переносится, без overwrite существующий не заменяется (409). extract=true распаковывает zip в папку, проверяя каждую запись до записи (zip slip, права, лимиты limits.maxExtractFiles и maxExtractBytes). POST /files/fetch скачивает по http и https (files.fetch.httpsOnly оставляет только https), отказывает во внутренних адресах и редиректах на них (files.fetch.privateAddresses пускает), сверяет sha256, отвечает источником и Content-Type. Программы требуют host:execute и в upload, и в zip, и в fetch (до скачивания). Ответ несёт apply, аудит — путь, размер, sha256 и адрес без query. Проверено тестами, сборкой и на живых Paper, Fabric и NeoForge. Вики (API-Files, Configuration, Reverse-proxy с лимитами прокси) и CHANGELOG.md обновлены, на Moonlands nginx пропускает до 32 МиБ. Дальше: инструменты в minecraft-mcp и панель (TASK-1.14).
<!-- SECTION:FINAL_SUMMARY:END -->
