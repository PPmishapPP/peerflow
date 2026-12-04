# Развёртывание на сервере

Как работает стенд PeerFlow (`https://demiapp.ru:8443/`) и его автодеплой.

## Как устроено

Схема: **CI собирает образ → GHCR → сервер скачивает готовый образ**.

```
GitHub Actions CI (push в master)
  ├── web:    lint, typecheck, тесты, сборка
  ├── backend: тесты на PostgreSQL, bootJar, проверка содержимого
  └── image:  Docker-образ, smoke-тест, публикация :sha-<коммит>
                     │
                     ▼  workflow_run после зелёного CI
GitHub Actions Deploy
  └── ssh deploy@demiapp.ru → sudo peerflow-deploy <sha>
                     │
                     ▼
Сервер /opt/peerflow
  ├── .env              — секреты (права 600)
  ├── current-image     — какой образ работает сейчас
  └── app/              — клон репозитория в состоянии деплоимого коммита
```

На сервере **ничего не пересобирается**: `docker compose up -d --no-build`
запускает образ, собранный и проверенный в CI. Меняется только тег образа.

Ключевые файлы:

| Файл | Что задаёт |
|---|---|
| `.github/workflows/ci.yml` | Проверки и публикация образа |
| `.github/workflows/deploy.yml` | Автодеплой и ручная выкатка |
| `scripts/deploy/peerflow-deploy.sh` | Единственная точка выкатки на сервере (`/usr/local/bin/peerflow-deploy`) |
| `backend/compose.prod.yaml` | Стек `postgres` + `backend`; образ берётся из `PEERFLOW_IMAGE` |
| `backend/Dockerfile` | Сборка образа: клиент + сервер |
| `backend/.env.example` | Шаблон секретов стенда |

Секреты лежат **вне** клона (`/opt/peerflow/.env`), поэтому `git checkout` их
не трогает. Данные — в named volumes (`peerflow_postgres_data`,
`peerflow_attachments`).

## Обычный путь: автодеплой

1. Изменения вливаются в `master`.
2. На `push` в `master` запускается `CI`. Пока он не зелёный, стенд не
   трогается.
3. После успешного `CI` запускается `Deploy`: образ
   `ghcr.io/ppmishappp/peerflow-backend:sha-<коммит>` скачивается на стенд,
   стек перезапускается, health проверяется изнутри и снаружи.
4. Если health не прошёл или запущен не тот образ — автоматический откат на
   предыдущий.

Ничего нажимать не нужно. Смотреть — во вкладке **Actions**.

## Ручная выкатка

`Deploy` → **Run workflow** → указать ветку, тег или SHA. Джоба `build`
соберёт и опубликует образ, `deploy` выкатит его. Ручной запуск не требует
зелёного CI.

## Что нужно один раз настроить

### 1. Секреты GitHub

**Settings → Secrets and variables → Actions → Secrets:**

| Имя | Значение |
|---|---|
| `SSH_HOST` | `demiapp.ru` |
| `SSH_USER` | `deploy` |
| `SSH_PORT` | порт SSH, по умолчанию `22` |
| `SSH_PRIVATE_KEY` | приватный ключ пользователя `deploy`, файл целиком |
| `SSH_KNOWN_HOSTS` | вывод `ssh-keyscan -p <порт> demiapp.ru` (необязателен; подходит только для порта 22, для другого порта ключ сканируется сам) |

**Variables (необязательно):**

| Имя | Значение по умолчанию |
|---|---|
| `PUBLIC_URL` | `https://demiapp.ru:8443` |

Пакет GHCR публичный, поэтому секретов для входа в реестр не нужно. Если
пакет станет приватным, положите на сервер PAT с `read:packages` в
`/opt/peerflow/.ghcr-token` (права `600`, владелец root) — скрипт выкатки
войдёт в реестр сам.

Токен реестра **не** передаётся из Actions: ни аргументом (виден в `ps`), ни
через stdin (может попасть в лог). Он лежит только на сервере.

### 2. Учётная запись `deploy` на сервере

```bash
# пользователь без пароля, вход только по ключу
useradd --create-home --shell /bin/bash deploy
mkdir -p /home/deploy/.ssh && chmod 700 /home/deploy/.ssh

# публичный ключ с префиксом restrict: без PTY, forwarding и агента
echo 'restrict ssh-ed25519 AAAA... ci@peerflow' > /home/deploy/.ssh/authorized_keys
chmod 600 /home/deploy/.ssh/authorized_keys
chown -R deploy:deploy /home/deploy/.ssh
```

### 3. Скрипт выкатки и sudo на один скрипт

```bash
install -o root -g root -m 0755 scripts/deploy/peerflow-deploy.sh \
  /usr/local/bin/peerflow-deploy

cat > /etc/sudoers.d/peerflow <<'EOF'
deploy ALL=(root) NOPASSWD: /usr/local/bin/peerflow-deploy
EOF
chmod 0440 /etc/sudoers.d/peerflow
visudo -c
```

Не `%sudo`, не `ALL=(ALL) ALL`: при компромате ключа атакующий умеет ровно
одно действие — выкатить уже опубликованный образ.

### 4. Проверка изоляции

```bash
sudo -n -l                              # только peerflow-deploy
sudo -n cat /opt/peerflow/.env          # ОЖИДАЕМ: отказано
sudo -n bash -c 'id'                    # ОЖИДАЕМ: отказано
systemctl restart peerflow              # ОЖИДАЕМ: отказано (без sudo)
```

### 5. Видимость пакета GHCR

Пакет `peerflow-backend` должен быть **публичным**: сервер тянет образ без
логина. Проверить: `docker pull ghcr.io/ppmishappp/peerflow-backend:latest`
на сервере без `docker login` должен succeed.

## Настройки репозитория GitHub

Это не файлы в git, а состояние настроек — их нужно один раз завести руками
и проверять при переносе репозитория.

| Настройка | Значение |
|---|---|
| Ruleset `master-protection` | Обязательный PR, обязательные проверки `Клиент: проверки и сборка`, `Сервер: тесты и jar`, `Образ: сборка, проверка, публикация`; запрет force-push и удаления; `bypass_actors` пуст — правилу подчиняется и админ |
| Среда `test-stand` | Deployment branch policy: только `master` |
| Dependabot alerts и security updates | включены |
| Secret scanning push protection | включён |

## Доступ к серверу по SSH (`BR-ENV-5`)

На стенде принимается **только вход по ключу**. Пароль отклоняется для всех
учётных записей, включая `root`. Политика — файл на сервере:

`/etc/ssh/sshd_config.d/10-peerflow-hardening.conf`

```
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin prohibit-password
```

Он должен сортироваться **раньше** `50-cloud-init.conf`, иначе `cloud-init`
вернёт вход по паролю при следующей загрузке: sshd берёт первое значение
параметра. Проверять надо действующее значение, а не текст одного файла:

```bash
sshd -T | grep -E '^(passwordauthentication|permitrootlogin) '
# ОЖИДАЕМ: passwordauthentication no
#          permitrootlogin without-password   ("without-password" = prohibit-password)
```

Проверить, что ключ пускает, а пароль нет:

```bash
ssh root@demiapp.ru 'echo ok'                                   # ОЖИДАЕМ: ok
ssh -o PubkeyAuthentication=no -o PreferredAuthentications=password root@demiapp.ru
# ОЖИДАЕМ: Permission denied (publickey)
```

### fail2ban

`/etc/fail2ban/jail.d/peerflow-sshd.local`: 5 неудач за 10 минут → бан на час,
действие `nftables`, `ignoreip` — только loopback. Порядок работы при ложном
бане (например, если ключ ошиблись 5 раз):

```bash
fail2ban-client status sshd                     # кто забанен
fail2ban-client set sshd unbanip <адрес>        # снять бан
fail2ban-client get sshd bantime                # действующее значение: 3600
```

Белого списка по IP нет осознанно: постоянного адреса у администратора нет, а
вход по ключу под бан не попадает. Фаервол (`ufw`/`iptables`) не настраивается
по той же причине.

Проверить бан и разбан, не трогая реальных адресов:

```bash
fail2ban-client set sshd banip 203.0.113.7
fail2ban-client status sshd                     # адрес в списке
fail2ban-client set sshd unbanip 203.0.113.7
```

Зачем ruleset: `Deploy` запускается после зелёного CI на `master` и сразу
выкатывает ревизию на стенд. Без защиты ветки любой push в `master` уезжал бы
на стенд без проверок и без PR. С `bypass_actors: []` обойти правило нельзя
даже из аккаунта владельца — только через явное изменение ruleset.

Проверить, что защита жива:

```bash
git commit --allow-empty -m test && git push origin master   # ОЖИДАЕМ: отклонён
```

## Первый запуск (уже сделано на стенде)

1. Клон в `/opt/peerflow/app` (уже есть).
2. `/opt/peerflow/.env` по образцу `backend/.env.example` со случайными
   `POSTGRES_PASSWORD` и `PEERFLOW_JWT_SECRET` (≥ 32 символов).
3. nginx-конфиг и сертификат — см. ниже.
4. Первый деплой — через Actions (после того как `deploy.yml` попадёт в
   `master`), либо руками на сервере:
   ```bash
   sudo -n /usr/local/bin/peerflow-deploy <40-hex-sha>
   ```

## Проверка, что выкатка действительно произошла

«Зелёный прогон» ≠ «изменения на стенде». Пять команд на сервере:

```bash
cat /opt/peerflow/current-image                                   # какой тег записан
docker inspect --format '{{.Config.Image}}' $(docker compose -p peerflow ps -q backend)
curl -fsS http://127.0.0.1:8082/actuator/health                   # UP
git -C /opt/peerflow/app log -1 --format='%h %s'                  # какой коммит в клоне
curl -sS -o /dev/null -w '%{http_code}\n' https://demiapp.ru:8443/  # 200 снаружи
```

## Откат

Автоматически: при неудачном health скрипт возвращает предыдущий образ
(`/opt/peerflow/current-image` хранит его тег до перезаписи).

Вручную:

```bash
# список выкатанных образов
docker image ls ghcr.io/ppmishappp/peerflow-backend
# выкатить конкретный
sudo -n /usr/local/bin/peerflow-deploy <40-hex-sha-нужного-коммита>
```

> Миграции Flyway «вперёд» откатить нельзя: если новая миграция уже применена,
> возврат к старому коду потребует отката схемы отдельно.

## Доступ к базе с ПК

База стенда опубликована наружу (`BR-ENV-1`), поэтому подключаться можно любым
клиентом без SSH-туннеля.

| Параметр | Значение |
|---|---|
| Хост | `demiapp.ru` |
| Порт | `55432` (переопределяется `POSTGRES_PORT` в `/opt/peerflow/.env`) |
| База | `peerflow` |
| Пользователь | `peerflow` |
| Пароль | `POSTGRES_PASSWORD` из `/opt/peerflow/.env` |
| Режим | обычное подключение, без SSL |

Порт `5432` на этом сервере занят базой соседнего приложения `groupdating` —
не путать.

```bash
psql "host=demiapp.ru port=55432 dbname=peerflow user=peerflow"
```

> Порт открыт в интернет и защищён только паролем. На тестовом стенде это
> принято; боевое окружение так не настраивается.

## Зеркало Docker Hub (обязательно на этом сервере)

Сборка на сервере тянет базовые образы из Docker Hub, а он с `demiapp.ru`
отдаёт метаданные нестабильно. Если сборка на сервере всё ещё нужна
(`backend/deploy.sh`), в `/etc/docker/daemon.json`:

```json
{
  "registry-mirrors": [
    "https://mirror.gcr.io",
    "https://docker.m.daocloud.io"
  ]
}
```

Затем `systemctl restart docker`. На автодеплой это не влияет: образ приходит
из GHCR готовым.

## Ручная сборка на сервере (устаревший путь)

`bash backend/deploy.sh` по-прежнему пересобирает образ из клона. Он оставлен
для случая, когда GHCR недоступен, но в обычном цикле не нужен: выкатывать
надо проверенный образ, а не локальную пересборку.

## nginx

Конфиг — `backend/deploy/nginx-peerflow.conf`, устанавливается в
`/etc/nginx/sites-available/peerflow` и подключается симлинком. Проксирует
`8443` → `127.0.0.1:8082` без буферизации, чтобы SSE шёл сразу.

## Ограничения стенда

- Сертификат и домен — `demiapp.ru` (общий с соседним приложением); порт
  `8443`.
- Резервное копирование не настроено.
- Боевое окружение (`mayakspace.com`) этим конвейером не обслуживается.
