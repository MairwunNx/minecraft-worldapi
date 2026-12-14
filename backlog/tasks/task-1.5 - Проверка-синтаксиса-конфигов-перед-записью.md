---
id: TASK-1.5
title: Проверка синтаксиса конфигов перед записью
status: To Do
assignee: []
created_date: '2026-12-14T16:41:34Z'
labels:
  - files
milestone: m-0
dependencies:
  - TASK-1.4
parent_task_id: TASK-1
priority: high
type: feature
ordinal: 1500
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Сломанный YAML на сервере хуже, чем в коде. Плагин не включается или сбрасывает конфиг к стандартному, и это видно только после перезапуска. Агент, особенно на отступах YAML, ошибается часто.

## Что сделать

- **Разбор по расширению** перед записью (write, edit, set, загрузка текста, dryRun): yml и yaml — snakeyaml-engine-kmp через kaml (уже в core). json — kotlinx.serialization. conf и hocon — `com.typesafe.config` (уже в jar). toml — выбрать небольшой парсер (tomlj или ktoml) с relocation в `com.mairwunnx.worldapi.libs`, сравнив прирост jar. Если прирост большой, toml не проверять и записать это в notes. properties — только проверка `\u`-escape. json5 и прочее не проверяются.
- **Ошибка 400 `invalid_syntax`:** строка, колонка, сообщение парсера и три строки вокруг с номерами, как у `/files/read`. Ничего не пишется.
- **`force: true`** пишет и с ошибкой (шаблон, заготовка), ответ несёт `warnings`.
- **Файл, сломанный до правки,** не блокирует правку, которая его не чинит: запись проходит с `warnings: ["already invalid before this change at line N"]`. Иначе агент не сможет чинить файл по шагам.
- Тесты: YAML с табом в отступе, незакрытая кавычка, повтор ключа, JSON с запятой в конце, TOML с повтором таблицы.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 Запись YAML, JSON, HOCON и (если решено) TOML с ошибкой отвечает invalid_syntax со строкой, колонкой и фрагментом и ничего не пишет
- [ ] #2 force: true пишет и возвращает warnings
- [ ] #3 Правка уже сломанного файла проходит с предупреждением
- [ ] #4 Решение по TOML и прирост jar записаны в notes, тесты, вики и CHANGELOG.md обновлены
<!-- AC:END -->
