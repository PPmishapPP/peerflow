# Tasks

## 1. Локальные проверки, которые CI повторяет

- [x] 1.1 `web/`: `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`,
  `npm run build` — зелёные (275 тестов, 26 файлов).
- [x] 1.2 `backend/`: `gradlew test` — зелёные (Testcontainers, PostgreSQL).
- [x] 1.3 `actionlint` 1.7.12 на `.github/workflows/ci.yml` и `deploy.yml` —
  0 замечаний.
- [x] 1.4 `shellcheck` 0.10.0 на всех извлечённых `run:`-блоках и на
  `scripts/deploy/peerflow-deploy.sh` — 0 замечаний.
- [x] 1.5 Зеркало Maven Central отдаёт те же `sha1`, что и централь
  (`spring-boot-4.2.0.pom`, `mapstruct-1.6.3.pom`), и `200` на нужные jar.
- [x] 1.6 Образ `backend/Dockerfile` собирается локально; в
  `BOOT-INF/classes/static/index.html` и `application.yml` на месте.
- [x] 1.7 Стек из `backend/compose.prod.yaml` поднят локально с образом из
  «CI» (`sha-<коммит>`, `--no-build`): health `UP`, `/` = 200,
  `/api/proposals` = 401, в контейнере запущен именно этот тег.

## 2. CI

- [x] 2.1 `.github/workflows/ci.yml`: джобы `web` → `backend` → `image`, запуск
  на `pull_request` и `push` в `master`.
- [x] 2.2 Серверная джоба: `chmod +x gradlew`, удаление машинного
  `org.gradle.java.home`, раздельные `cache-dependency-path`.
- [x] 2.3 Проверка содержимого jar: клиент и `application.yml` внутри.
- [x] 2.4 Джоба `image`: сборка, проверка содержимого образа, smoke-тест на
  `services.postgres`, публикация в GHCR только на `push` в `master`.
- [x] 2.5 Явный `if` у джобы `image` (`needs.backend.result == 'success'`).
- [x] 2.6 `backend/settings.gradle.kts` и `build.gradle.kts`: зеркало Maven
  Central первым репозиторием, `mavenCentral()` запасным.

## 3. Деплой

- [x] 3.1 `.github/workflows/deploy.yml`: `workflow_run` CI на `master`,
  `concurrency: production / cancel-in-progress: false`, `workflow_dispatch`
  для ручной выкатки.
- [x] 3.2 Джоба `build` только для ручного запуска (сборка и публикация
  образа), джоба `deploy` с явным `if` по прямой зависимости и по `conclusion`.
- [x] 3.3 Шаг проверки секретов по именам; чистка `\r`/пробелов, проверка ключа
  `ssh-keygen -y`, сборка ключа из одной строки, stderr ssh не глушится.
- [x] 3.4 Проверка стенда снаружи: `/` = 200, `/api/proposals` = 401,
  `/actuator/health` = `UP`.
- [x] 3.5 `scripts/deploy/peerflow-deploy.sh`: `git checkout` деплоимого
  коммита, `docker pull sha-<коммит>`, `up -d --no-build`, ожидание health,
  сверка запущенного образа, откат на предыдущий, уборка старых тегов.
- [x] 3.6 `backend/compose.prod.yaml`: `image: ${PEERFLOW_IMAGE:-…:latest}`;
  блок `build` сохранён для ручной сборки.
- [x] 3.7 `backend/.env.example`: описан `PEERFLOW_IMAGE`.

## 4. Сервер (одноразовая настройка)

- [x] 4.1 Пользователь `deploy` (без пароля, вход только по ключу), ключ с
  префиксом `restrict`, `sudoers.d/peerflow` только на
  `/usr/local/bin/peerflow-deploy`, скрипт установлен (sha256 совпал).
- [x] 4.2 Проверка изоляции: `sudo -n -l` — только скрипт;
  `sudo -n cat /opt/peerflow/.env`, `sudo -n /bin/bash -c id`,
  `systemctl restart peerflow` — отказано.
- [x] 4.3 Сценарии секретов прогнаны на Linux-раннере в контейнере
  (`ubuntu:24.04`, `openssh-client`): нормальный ключ, ключ одной строкой,
  ключ с CRLF, хост с пробелом и порт с `\r` — во всех случаях SSH
  установился и скрипт вызван, ошибочный sha отвергнут с понятным текстом.
- [x] 4.4 Секреты GitHub заведены: `SSH_HOST`, `SSH_USER`, `SSH_PORT`,
  `SSH_PRIVATE_KEY`, `SSH_KNOWN_HOSTS`.
- [x] 4.5 Сквозная проверка скрипта выкатки на живом стенде под учёткой
  `deploy`: образ подставлен локально под тег `sha-<коммит>`, скрипт
  отработал, health `UP`, `current-image` записан, снаружи 200; стек не
  тронут, тестовый тег удалён. По итогам исправлены две ошибки: пропуск
  `docker pull` для уже скачанного образа и сверка запущенного образа по
  **id**, а не по тегу (compose не пересоздаёт контейнер, если образ тот же,
  и `Config.Image` остаётся старым).
- [x] 4.6 Пакет GHCR публичный: сервер скачал образ без логина (в логе
  `Status: Downloaded newer image`), секреты реестра не понадобились.
- [x] 4.7 Первый прогон через Actions после слияния в `master`: `CI` зелёный,
  `Deploy` сработал по `workflow_run` (6 минут, из них ~5 — скачивание 700 МБ).
  На стенде: `current-image` = `sha-ffcb454`, `docker inspect` показывает тот
  же тег, клон на том же коммите, health `UP`, снаружи `/` = 200,
  `/api/proposals` = 401. Запись в `/app/storage` есть.

## 5. Документация и требования

- [x] 5.1 `backend/deploy/README.md`: как устроен автодеплой, что где лежит,
  как откатиться, какие секреты нужны.
- [x] 5.2 `docs/architecture.md`: раздел «Развёртывание» — конвейер, файлы,
  трассировка `BR-ENV-2`–`BR-ENV-4`.
- [x] 5.3 `openspec validate --all --strict` — без ошибок (18 items).
- [x] 5.4 Change заархивирован в `openspec/changes/archive/`, дельта влита в
  `openspec/specs/product-baseline/spec.md`.
- [x] 5.5 Повторная проверка стенда после архивации: `current-image` и
  запущенный контейнер совпадают, health `UP`, снаружи 200.
