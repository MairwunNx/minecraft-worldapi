---
id: TASK-1.9
title: Скачивание файла или папки архивом
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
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
- [ ] #1 Один файл скачивается байт в байт с sha256 в заголовке
- [ ] #2 Папка или несколько путей скачиваются zip-архивом, который открывается на Windows, macOS и Linux без сторонних программ
- [ ] #3 Закрытые пути, files.hidden и логи без logs:read в архив не попадают
- [ ] #4 Превышение limits.maxDownloadBytes отвечает 413 too_large до начала передачи
- [ ] #5 Вики (Files API, Configuration) и CHANGELOG.md обновлены
<!-- AC:END -->
