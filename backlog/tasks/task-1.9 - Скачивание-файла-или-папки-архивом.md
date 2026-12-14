---
id: TASK-1.9
title: Скачивание файла или папки архивом
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T18:53:18Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.2
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1900
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Владелец хочет, чтобы агент быстро забирал к себе нужные файлы или целую папку: один файл как есть, несколько или папку — архивом, который открывается на любой ОС.

## Что сделать

- **`GET /files/download?path=…`**, можно несколько `path` и `name` (glob из TASK-1.2) как фильтр. Один обычный файл приходит как есть: `application/octet-stream`, `Content-Disposition`, sha256 в заголовке. Папка или несколько путей — поток zip: пути относительно папки сервера, время изменения сохранено, закрытых путей, `files.hidden` и логов без `logs:read` в нём нет.
- **Почему zip:** его без сторонних программ открывают Проводник Windows, macOS и Linux (`unzip`, `bsdtar`), а Java пишет его без зависимостей.
- **Лимит `limits.maxDownloadBytes`** (1 ГиБ по умолчанию). Размер считается до начала ответа. Сверх — 413 `too_large` с размером и советом сузить путь или шаблон.
- **Мир на работающем сервере:** файлы регионов пишутся на ходу. В вики и в описании эндпоинта — сначала `POST /server/save`.
- **Поток** на IO-диспетчере, без чтения целиком в память. Проверить файл больше 2 ГиБ, если лимит поднят.
- **Права:** `files:read`, логи — `logs:read`.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Один файл скачивается байт в байт с sha256 в заголовке
- [x] #2 Папка или несколько путей скачиваются zip-архивом, который открывается на Windows, macOS и Linux без сторонних программ
- [x] #3 Закрытые пути, files.hidden и логи без logs:read в архив не попадают
- [x] #4 Превышение limits.maxDownloadBytes отвечает 413 too_large до начала передачи
- [x] #5 Вики (Files API, Configuration) и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. limits.maxDownloadBytes (1 ГиБ) в WorldApiConfig и config.yml.
2. DSL эндпоинтов: ответ-поток Download (тип, имя, длина, заголовки, запись в OutputStream), download(...) в EndpointGroup, повторяемые query-параметры (queries), OpenAPI: binary-ответы application/octet-stream и application/zip, массив path, 404 и 413.
3. ServerFiles.pack: обход путей без ссылок на папки, без denied/files.hidden и невидимого (logs без logs:read), фильтр name (glob относительно каждого пути), пути относительно папки сервера, без повторов; размер и число файлов до ответа, сверх — 413 too_large. ServerFiles.zip пишет поток zip с временем изменения, сжатое уже (mca, gz, zip, jar, png…) без повторного сжатия.
4. GET /files/download в FileRoutes: один файл как есть (octet-stream, Content-Disposition, X-SHA256, Content-Length), иначе zip. Права files:read, логи — logs:read; поток на IO.
5. Тесты: FilesTest (pack, zip, hidden, logs) и FileRoutesTest (байт в байт, sha256, zip, 413 до передачи, права).
6. openapi.json, проверка на живых Paper, Fabric, NeoForge (curl, unzip, bsdtar, файл > 2 ГиБ), вики API-Files и Configuration, CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Сделано: GET /files/download в FileRoutes (core, значит и моды). DSL эндпоинтов получил ответ-поток Download и download(...), повторяемые query-параметры (QueryParam.repeated, ApiCall.queries), OpenAPI описывает binary-ответы application/octet-stream и application/zip, path как массив, 404 и 413. ServerFiles.pack обходит пути и считает размер до ответа, ServerFiles.zip пишет zip потоком, ServerFiles.digest считает sha256 частями. limits.maxDownloadBytes (1 ГиБ) в WorldApiConfig и config.yml.
Решения: один path на обычный файл — файл как есть с Content-Length и X-SHA256 (hex, как sha256 в /files/read); хэш и длина из одного чтения, ответ отдаёт ровно эти байты. Папка, несколько path (до 50) — zip; name оставляет только подходящие файлы и убирает пустые папки. Сверх лимита или 200 000 файлов — 413 too_large до первого байта; нечего отдать — 404. Уже сжатое (mca, gz, jar, png и т. п.) идёт в zip без повторного сжатия. Ссылки на папки не обходятся, ссылки наружу и закрытое не попадают; имена в zip в UTF-8 с флагом EFS.
Проверено: FilesTest и FileRoutesTest, ./gradlew build, paper_smoke, fabric_smoke, neoforge_smoke. На живых Paper, Fabric и NeoForge через curl: файл байт в байт (cmp) и X-SHA256 = shasum; zip папки проходит unzip -t и bsdtar, распакованное совпадает (diff -r), время изменения сохранено; токен с files:read получает корень без logs/ и папки WorldAPI, logs без logs:read — 403, папка WorldAPI — file_denied; несколько path с name без повторов; мир после POST /server/save — целый zip. Paper с лимитом 4 ГиБ: файл 2,4 ГиБ скачан с верным sha256, zip с ним проходит unzip -t; Fabric и NeoForge с лимитом 1 ГиБ: 413 too_large за ~60 мс, тело 129 байт.
Windows: Проводник вживую не открывался. Формат стандартный (deflate, UTF-8 флаг, zip64 от Java), а bsdtar, который открыл архив, — это и tar.exe из Windows 10+. Старый unzip в macOS показывает кириллические имена кракозябрами (собран без Unicode), bsdtar и Archive Utility — верно.

Решение владельца (2026-12-14): limits.maxDownloadBytes по умолчанию 2 ГиБ вместо 1 ГиБ — поток не держит файл в памяти, так что это безопасно.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
GET /files/download отдаёт один файл как есть (octet-stream, Content-Length, Content-Disposition, X-SHA256) или папку и несколько путей zip-потоком с путями относительно папки сервера и временем изменения. В архив попадает только то, что клиент прочитал бы по одному: без папки WorldAPI, files.hidden, ссылок наружу и logs/ без logs:read. Размер считается до ответа: сверх limits.maxDownloadBytes (1 ГиБ) или 200 000 файлов — 413 too_large с размером. Для этого DSL эндпоинтов научился потоковым ответам и повторяемым query-параметрам, OpenAPI их описывает. Проверено тестами, сборкой и на живых Paper, Fabric и NeoForge, включая файл 2,4 ГиБ. Вики (API-Files, Configuration) и CHANGELOG.md обновлены. Дальше: инструмент в minecraft-mcp и панель (TASK-1.14).
<!-- SECTION:FINAL_SUMMARY:END -->
