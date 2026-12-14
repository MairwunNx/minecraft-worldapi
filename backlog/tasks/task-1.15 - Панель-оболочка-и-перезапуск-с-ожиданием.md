---
id: TASK-1.15
title: 'Панель: оболочка и перезапуск с ожиданием'
status: Done
assignee:
  - '@claude'
created_date: '2026-12-14T16:41:35Z'
updated_date: '2026-12-14T21:43:29Z'
labels:
  - panel
  - server
milestone: m-0
dependencies:
  - TASK-1.11
  - TASK-1.12
parent_task_id: TASK-1
priority: medium
type: feature
ordinal: 2500
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Оболочка (TASK-1.11) и ожидание перезапуска (TASK-1.12) должны быть и в панели.

## Что сделать

- **Страница Console:** вкладка Shell, когда включён `shell.enabled` и есть `host:execute`. Ввод команды, вывод, код выхода, история команд за сессию. Когда выключено — объяснение, как включить в config.yml.
- **Диалог перезапуска:** после отсчёта панель показывает стадии «останавливается → недоступен → загружается → работает» по `phase` и `bootId`. Затем — отчёт о загрузке (TASK-1.12): невключившиеся плагины и ошибки по источникам.
- **Проверить,** что сессия панели переживает перезапуск. Если нет — после перезапуска вход, а не ошибка.
- Все строки — в `en.json`. Проверка в браузере, как в TASK-1.14.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Вкладка Shell выполняет команду и показывает вывод и код выхода, без прав или с выключенным ключом объясняет почему
- [x] #2 Перезапуск из панели доходит до «работает» и показывает отчёт о загрузке
- [x] #3 Проверено в браузере на 1366 и 360 px, вики (Panel) и CHANGELOG.md обновлены
<!-- AC:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. API: GET /server/shell (host:execute) — enabled, shell, таймауты и лимит, чтобы панель знала, включён ли ключ, до первой команды. Тест в ShellRoutesTest, openapi.json, в одиночной игре пути нет (Runtime отфильтрует по пути).
2. Console: вкладки Console и Shell (Shell — только с host:execute). Shell: команда, папка (cwd), таймаут; вывод, код выхода, время, timedOut, truncated; история за сессию в кэше запросов и ↑/↓. Выключено — объяснение и ключ config.yml.
3. Диалог перезапуска (RestartWatch в layout): по данным ["restart"] после отсчёта опрашивает GET /server раз в секунду: «останавливается» (тот же bootId, stopping) → «недоступен» (ошибка сети, 5xx) → «загружается» (новый bootId, starting) → «работает». Затем GET /server/startup: время загрузки, невключившиеся плагины, ошибки и предупреждения по источникам. Для stop — те же стадии с ожиданием возврата.
4. Сессия: хранится в базе, должна пережить перезапуск; 401 уводит на вход глобальным обработчиком — проверить на живом сервере.
5. en.json, bun run typecheck, ./gradlew build, локальный Paper с shell.enabled, Playwright на 1366 и 360 px; вики Admin-panel (и API-Server для GET), CHANGELOG.md.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
API: GET /server/shell (host:execute) отвечает enabled, shell, таймауты и maxRunning: панель знает, включён ли ключ, до первой команды. В одиночной игре пути нет (Runtime фильтрует по пути, и GET тоже).
Панель: admin/src/pages/shell.tsx — вкладка Shell на странице Console (только с host:execute); обе вкладки живут вместе, история команд — в кэше запросов до закрытия панели, ↑/↓. Выключенный ключ — объяснение и фрагмент config.yml. admin/src/components/restart-watch.tsx в layout: после отсчёта опрашивает GET /server раз в секунду, стадии идут только вперёд (тот же bootId и stopping → нет ответа → новый bootId starting → running), потом GET /server/startup; окно можно скрыть — тогда тост, когда сервер вернулся. 401 при опросе уходит в общий обработчик и ведёт на вход.
Найдено при проверке: время строк отчёта (StartupLine.at) — часы лога «22:35:03», не ISO; показывается как есть.
Проверено: bun run typecheck, ./gradlew build, локальный Paper 26.3-277 с Plan в цикле перезапуска (start-скрипт), Playwright на 1366 и 360 px: Tester (owner) — echo/ls (код 0), exit 3, cwd plugins, sleep 5 с таймаутом 1 с (остановлен), ↑ возвращает команду; перезапуск с отсчётом 3 с — stopping → unavailable (~6 с) → running (~10 с), loading на Paper мелькает быстрее опроса и отмечается пройденным; отчёт: время загрузки и прошлый запуск, все плагины включились, Plan 1 ошибка/1 предупреждение со строками. После перезагрузки страницы — всё ещё вошли: сессия в базе переживает перезапуск. shell.enabled: false + /worldapi reload — вкладка объясняет, как включить. Helper (admin) — вкладки Shell нет. Прокрутки вбок нет, отчётов CSP нет; в консоли только ERR_CONNECTION_REFUSED браузера на запросы и WebSocket, пока сервер лежит, — это и есть стадия «недоступен».
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Панель получила вкладку Shell и диалог перезапуска. Shell на странице Console видна с host:execute: команда, папка и таймаут, вывод, код выхода, время, timedOut и truncated, история за визит с ↑/↓; при выключенном shell.enabled — объяснение, как включить. Для этого добавлен GET /server/shell (host:execute): enabled, shell и лимиты. После отсчёта перезапуска или остановки панель с любой страницы следит за GET /server по phase и bootId (останавливается → недоступен → загружается → работает), затем показывает GET /server/startup: время загрузки против прошлого запуска, невключившиеся плагины, ошибки и предупреждения по источникам со строками. Сессия хранится в базе и переживает перезапуск; если её нет, 401 ведёт на вход. Проверено: ShellRoutesTest, ./gradlew build, локальный Paper в цикле перезапуска, Playwright на 1366 и 360 px под owner и admin, с включённым и выключенным ключом. Обновлены openapi.json, CHANGELOG.md (4.9.0), вики Admin-panel (Shell, Restarts, два снимка) и API-Server. Остаётся: на Paper «загружается» длится доли секунды и видна пройденной, на модах её нет; minecraft-mcp не перегенерирован под новый GET.
<!-- SECTION:FINAL_SUMMARY:END -->
