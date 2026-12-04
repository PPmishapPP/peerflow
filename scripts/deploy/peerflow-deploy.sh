#!/usr/bin/env bash
#
# Устанавливается на сервер как /usr/local/bin/peerflow-deploy и вызывается
# только через sudo из GitHub Actions (см. .github/workflows/deploy.yml):
#
#   sudo -n /usr/local/bin/peerflow-deploy <commit-sha>
#
# Что делает:
#   1. Приводит клон в /opt/peerflow/app к коммиту <sha>: оттуда берётся
#      compose-файл. Код приложения при этом НЕ пересобирается.
#   2. Тянет из GHCR образ peerflow-backend:sha-<sha> — тот самый, который
#      собрал и проверил CI.
#   3. Перезапускает стек, ждёт health на 127.0.0.1:8082 и проверяет, что
#      работает именно новый образ.
#   4. При неудаче откатывается на предыдущий образ.
#
# Идемпотентен: повторный запуск с тем же sha ничего не ломает.

set -euo pipefail

APP_ROOT="${PEERFLOW_APP_ROOT:-/opt/peerflow}"
REPO_DIR="$APP_ROOT/app"
COMPOSE_DIR="$REPO_DIR/backend"
COMPOSE_FILE="$COMPOSE_DIR/compose.prod.yaml"
ENV_FILE="${PEERFLOW_ENV_FILE:-$APP_ROOT/.env}"
IMAGE_REPO="${PEERFLOW_IMAGE_REPO:-ghcr.io/ppmishappp/peerflow-backend}"
CURRENT_FILE="$APP_ROOT/current-image"
HEALTH_URL="${PEERFLOW_HEALTH_URL:-http://127.0.0.1:8082/actuator/health}"

log() { printf '[%s] %s\n' "$(date '+%F %T')" "$*"; }
fail() { log "ОШИБКА: $*" >&2; exit 1; }

[[ $EUID -eq 0 ]] || fail "запускать нужно от root (sudo)"

SHA="${1:-}"
shift || true
while [[ $# -gt 0 ]]; do
  fail "неизвестный аргумент: $1"
done

[[ "$SHA" =~ ^[0-9a-f]{40}$ ]] || fail "ожидается полный sha коммита (40 hex), получено [$SHA]"
[[ -d "$REPO_DIR/.git" ]] || fail "нет клона репозитория: $REPO_DIR"
[[ -f "$ENV_FILE" ]] || fail "нет файла секретов: $ENV_FILE"

compose() { ( cd "$COMPOSE_DIR" && docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" "$@" ); }

wait_healthy() {
  local body
  # shellcheck disable=SC2034  # счётчик нужен только как ограничитель попыток
  for attempt in $(seq 1 60); do
    # Без конвейера: при pipefail `curl | grep -q` даёт SIGPIPE и падает
    # на живом сервисе.
    body="$(curl -fsS --max-time 3 "$HEALTH_URL" 2>/dev/null || true)"
    if [[ "$body" == *'"status":"UP"'* ]]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

running_image() {
  local id
  id="$(compose ps -q backend 2>/dev/null || true)"
  [[ -n "$id" ]] || return 0
  # Тег, под которым контейнер запущен (для сообщений и откатов).
  docker inspect --format '{{.Config.Image}}' "$id" 2>/dev/null || true
}

running_image_id() {
  local id
  id="$(compose ps -q backend 2>/dev/null || true)"
  [[ -n "$id" ]] || return 0
  docker inspect --format '{{.Image}}' "$id" 2>/dev/null || true
}

image_id() {
  docker image inspect --format '{{.Id}}' "$1" 2>/dev/null || true
}

# --- 1. Инфраструктура из того же коммита, что и образ ----------------------
# compose-файл и nginx-конфиг живут в git; образ их не содержит. Поэтому клон
# приводится к деплоимому коммиту, а приложение берётся из образа CI.
# Ветку не переключаем (detached HEAD): это рабочая копия для деплоя, а не
# чья-то ветка разработки.
log "обновление клона до $SHA"
git -C "$REPO_DIR" fetch --prune --quiet origin
git -C "$REPO_DIR" cat-file -e "$SHA^{commit}" \
  || fail "коммит $SHA не найден в origin — сначала запушьте его"
git -C "$REPO_DIR" -c advice.detachedHead=false checkout --force --quiet "$SHA"
[[ -f "$COMPOSE_FILE" ]] || fail "в коммите $SHA нет $COMPOSE_FILE"

PREVIOUS="$(cat "$CURRENT_FILE" 2>/dev/null || running_image || true)"
TARGET="$IMAGE_REPO:sha-$SHA"

log "целевой образ: $TARGET"
log "текущий образ: ${PREVIOUS:-<неизвестен>}"

# --- 2. Образ из CI --------------------------------------------------------
# Пакет GHCR публичный, и логин не нужен. Если пакет сделают приватным,
# положите на сервер PAT с read:packages в файл $APP_ROOT/.ghcr-token
# (права 600, владелец root) — скрипт войдёт в реестр сам. Токен не
# передаётся ни через аргументы, ни через stdin: он виден в `ps` и в логе.
if [[ -s "$APP_ROOT/.ghcr-token" ]]; then
  log "вход в GHCR по $APP_ROOT/.ghcr-token"
  docker login ghcr.io -u "${PEERFLOW_GHCR_USER:-ppmishappp}" \
    --password-stdin < "$APP_ROOT/.ghcr-token"
fi

log "скачивание образа"
if docker image inspect "$TARGET" >/dev/null 2>&1; then
  # Повторный деплой того же коммита: образ уже здесь, сеть не нужна.
  log "образ уже скачан локально — pull пропущен"
else
  docker pull "$TARGET" \
    || fail "не удалось скачать $TARGET (образ ещё не опубликован или пакет приватный; см. $APP_ROOT/.ghcr-token)"
fi

# --- 3. Перезапуск и проверка ----------------------------------------------
switch_to() {
  local image="$1"
  # PEERFLOW_IMAGE подставляет образ в compose.prod.yaml.
  export PEERFLOW_IMAGE="$image"
  compose up -d --no-build --remove-orphans
}

log "перезапуск стека на $TARGET"
switch_to "$TARGET"

# Вложения (аватары) пишутся под пользователем образа. Если uid в образе
# сменился, named volume остаётся принадлежать старому — загрузка аватара
# начинает отвечать 500, и узнать об этом можно только из жалобы. Проверяем
# запись и громко предупреждаем. Откат тут не помогает: причина в томе,
# а не в образе, поэтому деплой не валим.
storage_writable() {
  compose exec -T backend sh -c \
    'touch /app/storage/.write-check && rm -f /app/storage/.write-check' >/dev/null 2>&1
}

# Сверяем идентификаторы образов, а не теги: compose, увидев тот же образ под
# другим именем, контейнер не пересоздаёт, и в `Config.Image` остаётся старый
# тег. Проверка по тегу дала бы ложное «работает не тот образ».
TARGET_ID="$(image_id "$TARGET")"
[[ -n "$TARGET_ID" ]] || fail "не удалось определить id образа $TARGET"

if wait_healthy && [[ "$(running_image_id)" == "$TARGET_ID" ]]; then
  printf '%s\n' "$TARGET" > "$CURRENT_FILE"
  chmod 644 "$CURRENT_FILE"
  log "стенд здоров, запущен $TARGET"
  if ! storage_writable; then
    log "ВНИМАНИЕ: нет записи в /app/storage — загрузка аватаров будет отвечать 500."
    log "  Проверьте владельца тома: docker compose ... exec -T backend ls -ld /app/storage"
  fi
  # Старые образы того же репозитория копятся по ~700 МБ: чистим всё, кроме
  # текущего и предыдущего (предыдущий нужен для отката).
  docker image ls "$IMAGE_REPO" --format '{{.Repository}}:{{.Tag}}' \
    | grep -v -x -e "$TARGET" -e "$PREVIOUS" \
    | xargs -r -n1 docker image rm >/dev/null 2>&1 || true
  exit 0
fi

log "health не прошёл или работает не целевой образ — откатываюсь"
compose logs --tail=80 backend || true

if [[ -n "$PREVIOUS" ]]; then
  switch_to "$PREVIOUS" || true
  if wait_healthy; then
    log "откат на $PREVIOUS успешен"
  else
    log "откат не помог — нужно ручное вмешательство"
  fi
else
  log "предыдущего образа нет — откатываться некуда"
fi
exit 1
