# Развёртывание на сервере

Как обновлять backend на тестовом сервере (`https://demiapp.ru:8443/`).

## Как устроено

Схема: **git-клон репозитория + docker compose**. Код обновляется через
`git pull`, образ пересобирается на сервере.

```
/opt/peerflow/            — каталог развёртывания (в git не попадает)
├── .env                  — секреты (права 600)
└── app/                  — git-клон репозитория PeerFlow
    └── backend/
        ├── compose.prod.yaml
        ├── deploy.sh
        └── deploy/nginx-peerflow.conf
```

Образ собирается из корня клона (`context: ..`): в него входят и сервер
(`backend/`), и веб-клиент (`web/`), который собирается первым шагом
`Dockerfile` и раздаётся тем же сервером. Отдельного контейнера для клиента нет.

Секреты лежат **вне** клона, поэтому обновление кода их не трогает. Данные —
в named volumes (`peerflow_postgres_data` и `peerflow_attachments`), их можно
посмотреть так: `docker volume ls | grep peerflow`.
Имя проекта зафиксировано в `compose.prod.yaml` (`name: peerflow`), так что
имена контейнеров и томов не зависят от каталога.

> Вложения — named volume, а не каталог на хосте: Docker сам выставляет
> владельца из образа. С bind-mount каталог принадлежал бы `root`, и запись
> аватаров падала бы с `500`.

## Первый запуск (уже сделано на тестовом сервере)

1. Клонировать репозиторий в `/opt/peerflow/app`:
   ```bash
   git clone https://github.com/PPmishapPP/peerflow.git /opt/peerflow/app
   ```
2. Создать `/opt/peerflow/.env` (по образцу `backend/.env.example`) со
   случайными `POSTGRES_PASSWORD` и `PEERFLOW_JWT_SECRET` (≥ 32 символов):
   ```bash
   cp backend/.env.example ../.env
   openssl rand -hex 24      # пароль БД
   openssl rand -base64 48   # секрет JWT
   ```
3. Подключить nginx-конфиг и перезагрузить его:
   ```bash
   cp backend/deploy/nginx-peerflow.conf /etc/nginx/sites-available/peerflow
   ln -sf /etc/nginx/sites-available/peerflow /etc/nginx/sites-enabled/peerflow
   nginx -t && systemctl reload nginx
   ```
4. Запустить:
   ```bash
   cd /opt/peerflow/app && bash backend/deploy.sh
   ```

> Перед первым запуском настройте зеркало Docker Hub — см. раздел
> «Зеркало Docker Hub» ниже.

## Обновление после изменений в backend

На сервере — одна команда:

```bash
cd /opt/peerflow/app && bash backend/deploy.sh
```

Скрипт `backend/deploy.sh`:
- обновляет ветку (`git fetch` + `pull --ff-only`), по умолчанию `master`;
  другую ветку можно передать аргументом: `bash backend/deploy.sh phase-2`;
- пересобирает образ и перезапускает стек
  (`docker compose up -d --build`); веб-клиент пересобирается внутри образа;
- показывает статус и ждёт живости `http://127.0.0.1:8082/actuator/health`.

Проверить, что клиент раздаётся, можно без браузера:

```bash
curl -fsS http://127.0.0.1:8082/ | head -5      # оболочка клиента
curl -fsS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8082/api/proposals  # 401
```

Миграции Flyway применяются сами при старте backend — отдельного шага нет.
Данные и аватары сохраняются: том БД и каталог вложений не пересоздаются.

## Доступ к базе с ПК

База стенда опубликована наружу, поэтому подключаться можно любым клиентом
(psql, DBeaver, JDBC, панель БД в IDE) без SSH-туннеля. Это осознанная граница
тестовой площадки, `BR-ENV-1`; боевое окружение так не настраивается.

| Параметр | Значение |
|---|---|
| Хост | `demiapp.ru` |
| Порт | `55432` (переопределяется `POSTGRES_PORT` в `/opt/peerflow/.env`) |
| База | `peerflow` |
| Пользователь | `peerflow` |
| Пароль | `POSTGRES_PASSWORD` из `/opt/peerflow/.env` |
| Режим | обычное подключение, без SSL |

Порт `5432` на этом сервере занят базой соседнего приложения `groupdating` —
не путать: `groupdating` и `peerflow` — разные базы с разными паролями.

Пример подключения:

```bash
psql "host=demiapp.ru port=55432 dbname=peerflow user=peerflow"
```

Внутри стека backend по-прежнему ходит на `postgres:5432` по имени сервиса —
публикация порта на это не влияет.

> Порт открыт в интернет и защищён только паролем: файрвол на хосте выключен,
> ограничения по IP нет. На тестовом стенде это принято. Если стенд станет
> публичным, сначала закройте порт или введите роль с правами только на чтение.

## Зеркало Docker Hub (обязательно на этом сервере)

Сборка тянет базовые образы `eclipse-temurin:21-jdk` и `eclipse-temurin:21-jre`
из Docker Hub. С сервера `demiapp.ru` Docker Hub отдаёт метаданные нестабильно:
TCP и TLS-рукопожатие проходят (обычный `curl` к `auth.docker.io` отвечает
`200`), но демон `dockerd` получает таймаут при чтении ответа реестра. Сборка
падает на шаге:

```
ERROR [backend internal] load metadata for docker.io/library/eclipse-temurin:21-jdk
failed to fetch anonymous token: unable to decode token response: read tcp ... read: connection timed out
```

Это не дефект `Dockerfile` и не лечится офлайн-слоями: метаданные запрашиваются
всегда. Решение — тянуть образы через зеркало. В `/etc/docker/daemon.json`:

```json
{
  "registry-mirrors": [
    "https://mirror.gcr.io",
    "https://docker.m.daocloud.io"
  ]
}
```

Затем `systemctl restart docker`. Контейнеры с `restart: unless-stopped`
поднимутся сами; перезапуск затрагивает все стеки на хосте (в том числе
соседний `groupdating`). Проверка — `docker info | grep -A3 'Registry Mirrors'`.

> Если `/etc/docker/daemon.json` до этого не было, откат — удалить файл и
> перезапустить демон.

## Полезные команды

```bash
cd /opt/peerflow/app
docker compose --env-file /opt/peerflow/.env -f backend/compose.prod.yaml ps
docker compose --env-file /opt/peerflow/.env -f backend/compose.prod.yaml logs -f backend
docker compose --env-file /opt/peerflow/.env -f backend/compose.prod.yaml restart backend
```

## Откат

Вернуться на предыдущий коммит и пересобрать:

```bash
cd /opt/peerflow/app
git log --oneline -5
git checkout <нужный-коммит>
docker compose --env-file /opt/peerflow/.env -f backend/compose.prod.yaml up -d --build
```

> Миграции Flyway «вперёд» откатить нельзя: если новая миграция уже применена,
> возврат к старому коду потребует отката схемы отдельно. Для тестовой площадки
> проще поднять чистый том.

## Ограничения тестовой площадки

- Сертификат и домен — `demiapp.ru` (общий с соседним приложением); порт `8443`.
- CI/CD не настроен (вне рамок MVP): обновление запускается вручную.
- Резервное копирование не настроено.
