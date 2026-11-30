# Tasks

## 1. Требование

- [x] 1.1 Добавить `BR-CLIENT-1` в дельту `product-baseline`; проверить `openspec validate web-only-client --strict`.
- [x] 1.2 Переименовать `BR-WEB-3` в `web-client` через `RENAMED` (`FROM`/`TO`) и переписать его без ссылки на Android; `BR-WEB-5` — убрать сравнение «веб и Android».
- [x] 1.3 Проверить, что после `openspec archive` в `openspec/specs/web-client/spec.md` не осталось упоминаний Android, а `BR-CLIENT-1` появился в `product-baseline`.

## 2. Документация

- [x] 2.1 `AGENTS.md`: клиент — веб (`BR-CLIENT-1`), `android/` помечен замороженным, команды клиента заменены на `web/`, рамки MVP дополнены мобильными приложениями.
- [x] 2.2 `AGENTS.md`: записать операцию `RENAMED` в правила дельт — переименование не делается новой строкой заголовка.
- [x] 2.3 `README.md`: карта проекта (Android — заморожен), раздел «как всё устроено» (один клиент), быстрый старт и тесты без Android.
- [x] 2.4 `docs/architecture.md`: состояние на сегодня, схема, раздел 3 с пометкой о заморозке, раздел 4 как единственный клиент, Realtime и тесты.
- [x] 2.5 `android/README.md`: статус заморозки и условие возврата в шапке.
- [x] 2.6 `web/README.md`: веб — единственный поддерживаемый клиент, ограничения MVP.

## 3. Проверка

- [x] 3.1 `openspec validate --all --strict` — 13 из 13.
- [x] 3.2 `openspec archive web-only-client --yes` — дельта применилась: 1 добавлено, 2 изменено, 1 переименовано.
- [x] 3.3 Убедиться, что код, API, схема БД и `android/` не тронуты: `git status` показывает только спеки и документацию.

## Workflow follow-up

- Проверить соответствие дельты и кода на ревью.
- Архивировать change: `openspec archive web-only-client --yes`.
