# Сброс тестовой базы PeerFlow

Очищает данные тестового стенда, чтобы сквозной прогон начинался с чистого
сообщества. Схему и миграции не трогает: таблица `flyway_schema_history`
остаётся, сервер видит актуальную версию.

По умолчанию чистится **только** `peerflow_test` — ручная база `peerflow` и её
`backend/storage/` остаются нетронутыми. Вместе с данными удаляются вложения
прогона в `backend/storage-e2e/`.

```powershell
# по умолчанию тестовая БД usr/usr@localhost:5432/peerflow_test
pwsh scripts/e2e/reset-db.ps1

# без PowerShell 7 — тем же скриптом через Windows PowerShell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/reset-db.ps1

# свои параметры — переменными окружения
$env:PEERFLOW_E2E_DB_NAME='peerflow_test'
$env:PEERFLOW_DB_USER='usr'
$env:PEERFLOW_DB_PASSWORD='usr'
pwsh scripts/e2e/reset-db.ps1
```

Скрипт просит подтверждение, потому что данные удаляются безвозвратно.
Для неинтерактивного прогона добавьте `-Force`.

Защита от опечатки: если имя базы не оканчивается на `_test`, скрипт
откажется её чистить. Осознанный сброс другой базы — с флагом `-AllowMainDb`.

Перед сбросом остановите сервер прогона: Windows не даёт удалить открытые
файлы вложений. Если схему в тестовую базу ещё не накатывал Flyway, чистить
нечего — скрипт так и скажет и не упадёт.
