# Tasks

## 1. Требование и документация

- [x] 1.1 Добавить `BR-ENV-1` в дельту `product-baseline`; проверить `openspec validate test-db-remote-access --strict`.
- [x] 1.2 Обновить `docs/architecture.md`: публикация порта БД стенда, порт `55432`, строка в таблице «что где лежит»; проверить, что ссылки на файлы ведут в существующие пути.

## 2. Развёртывание

- [x] 2.1 `backend/compose.prod.yaml`: `ports: - "${POSTGRES_PORT:-55432}:5432"` у сервиса `postgres`, поправить шапку (сейчас там написано «наружу не публикуется»); проверить `docker compose -f backend/compose.prod.yaml config`, что порт подставляется из `.env` и по умолчанию.
- [x] 2.2 `backend/.env.example`: добавить `POSTGRES_PORT=55432` с комментарием, почему не `5432`.
- [x] 2.3 `backend/deploy/README.md`: раздел «Доступ к базе с ПК» — хост, порт, база, пользователь, где взять пароль, ограничения стенда.

## 3. Выкатка на стенд

- [x] 3.1 Добавить `POSTGRES_PORT=55432` в `/opt/peerflow/.env` и поднять стек; проверить `ss -ltnp`, что порт слушается, а `5432` соседнего стека не задет.
- [x] 3.2 Выполнить `bash backend/deploy.sh` на сервере; проверить, что `actuator/health` — `UP`, а контейнер `peerflow-postgres-1` публикует `0.0.0.0:55432`.

## 4. Проверка

- [x] 4.1 Подключиться с ПК к `demiapp.ru:55432` под ролью `peerflow`; выполнить `select count(*) from information_schema.tables where table_schema='public';` — число совпадает с тем, что видно внутри контейнера.
- [x] 4.2 Проверить отказ без пароля и с неверным паролем — соединение не устанавливается.
- [x] 4.3 Прогнать `openspec validate --all --strict`.

## Workflow follow-up

- Проверить соответствие дельты и кода на ревью.
- Архивировать change: `openspec archive test-db-remote-access --yes`.
