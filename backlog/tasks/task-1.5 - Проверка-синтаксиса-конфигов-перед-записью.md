---
id: TASK-1.5
title: Проверка синтаксиса конфигов перед записью
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:34Z'
updated_date: '2026-12-14T17:47:26Z'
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
- [x] #1 Запись YAML, JSON, HOCON и (если решено) TOML с ошибкой отвечает invalid_syntax со строкой, колонкой и фрагментом и ничего не пишет
- [x] #2 force: true пишет и возвращает warnings
- [x] #3 Правка уже сломанного файла проходит с предупреждением
- [x] #4 Решение по TOML и прирост jar записаны в notes, тесты, вики и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. core/files/Syntax.kt: разбор по расширению — yml/yaml через snakeyaml-engine-kmp напрямую (kaml запрещает якоря, несколько документов и сложные ключи) с проверкой повторных ключей; json и mcmeta — kotlinx.serialization; conf/hocon — com.typesafe.config без include; toml — tomlj (ktoml не ловит повтор таблицы и ключа); properties — только \u-escape. Пустой файл не проверяется.
2. Ошибка 400 invalid_syntax: ErrorDetail.syntax (format, line, column, message, context — строка и по три вокруг, нумерованные как /files/read).
3. FileWrite/FileEdit/FileSet.force; FileWritten.checkedAs и warnings. save() проверяет результат до dryRun и записи, списки (ops.json) тоже; сломанный до правки файл пишется с предупреждением «already invalid before this change at line N».
4. Тесты: SyntaxTest (таб, кавычка, повтор ключа, запятая в JSON, повтор таблицы TOML, HOCON, properties, валидные варианты) и FileRoutesTest (400, dryRun, force, пошаговая починка).
5. Прогон по реальным конфигам смоук-серверов на ложные срабатывания; прирост jar; WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build, смоуки, curl на локальном Paper; minecraft-mcp generate/typecheck; вики и CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
YAML проверяется snakeyaml-engine-kmp напрямую (implementation в core, тот же 4.0.1, что у kaml): kaml.parseToYamlNode отвергает якоря и алиасы, несколько документов и сложные ключи, а это валидный YAML. Повтор ключа ищется по дереву Compose, «<<» не считается. Таб глубже в отступе парсер описывает как «expected <block end>», поэтому сообщение дополняется «the line is indented with a tab…» и колонка указывает на таб. JSON (json, mcmeta) — строгий kotlinx, строка и колонка из offset, у висячей запятой — позиция запятой. HOCON — typesafe config (уже в jar через Ktor, теперь явная зависимость 1.4.10), include не читает ничего, колонки нет. properties — только \u. Пустой файл и прочие расширения не проверяются.
Решение по TOML: tomlj 1.1.1 (relocation org.tomlj и org.antlr.v4 на трёх платформах). ktoml 0.7.1 не ловит ни повтор таблицы, ни повтор ключа. Прирост jar Paper: 25 902 493 → 26 467 943 байт (+565 КБ, из них tomlj 166 КБ и ANTLR 291 КБ в сжатом виде, ~1,8 %) — признан приемлемым, TOML проверяется.
Ответ: ErrorDetail.syntax {format, line, column?, message, context}; FileWritten.checkedAs и warnings; force в write, edit, set. Списки (ops.json и т. п.) проверяются до применения. Загрузка текста (TASK-1.10) должна вызвать тот же checkSyntax.
Ложные срабатывания: прогон по 2479 конфигам из jar'ов плагинов и модов в кэшах смоуков и папке NeoForge-сервера. Сработали только реальные ошибки (в старых Allay-jar'ах lang mcbuddy 2.4.0 ключ server повторён) и диалект Plan (config.yml и locale с неэкранированными % и \§) — правки Plan проходят с предупреждением «already invalid», новый такой файл требует force.
Проверено: SyntaxTest (10 тестов), FileRoutesTest, WORLDAPI_UPDATE_OPENAPI=1 ./gradlew test, ./gradlew build с игровыми тестами, смоуки Paper, Fabric, NeoForge; curl на локальном Paper 26.3: таб в bukkit.yml, dryRun, \u в server.properties, запятая в ops.json, TOML, HOCON — 400 и файлы не тронуты; правка Plan config.yml проходит с предупреждением; force и пошаговая починка; отказы в аудите. minecraft-mcp: generate и tsc проходят, сгенерированное не коммитилось.

Решение владельца 2026-12-14: повтор ключа в YAML остаётся ошибкой invalid_syntax, а не предупреждением.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Перед каждой записью (/files/write, /files/edit, /files/set, dryRun и списки вроде ops.json) WorldAPI разбирает результат по расширению: YAML (snakeyaml-engine-kmp, с повтором ключа и табами), JSON и mcmeta, HOCON, TOML (tomlj) и \u-escape в .properties. Ошибка — 400 invalid_syntax с error.syntax: формат, строка, колонка, сообщение парсера и строка с тремя соседними с каждой стороны, нумерованные как /files/read; ничего не пишется. force: true пишет и возвращает warnings; файл, сломанный до правки, принимает правку, которая его не чинит, с предупреждением «already invalid before this change at line N». Ответ записи несёт checkedAs.
TOML проверяется: tomlj + ANTLR дают +456 КБ (~1,8 % jar), ktoml не ловит повторы. Проверено тестами, полной сборкой, смоуками трёх платформ, curl на локальном Paper и прогоном по 2479 реальным конфигам без ложных срабатываний. Вики (API-Files, REST-API) и CHANGELOG.md обновлены.
Дальше: загрузка текста (TASK-1.10) вызывает тот же checkSyntax; panel (TASK-1.14) может показывать error.syntax; инструменты minecraft-mcp — передать force и показать warnings.
<!-- SECTION:FINAL_SUMMARY:END -->
