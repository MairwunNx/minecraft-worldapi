---
id: TASK-1.10
title: 'Загрузка файлов: из тела запроса и по URL'
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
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
- [ ] #1 PUT /files/upload кладёт бинарный файл атомарно и не заменяет существующий без overwrite
- [ ] #2 extract=true распаковывает zip с проверкой каждого пути и защитой от zip slip
- [ ] #3 POST /files/fetch скачивает по https, отказывает во внутренних адресах и в редиректах на них, сверяет sha256
- [ ] #4 jar без host:execute не загружается ни upload, ни fetch
- [ ] #5 Тесты (zip slip, внутренние адреса, лимиты), вики и CHANGELOG.md обновлены
<!-- AC:END -->
