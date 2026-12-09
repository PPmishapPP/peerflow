<#
.SYNOPSIS
    Очищает тестовую базу PeerFlow для повторного сквозного прогона.

.DESCRIPTION
    По умолчанию работает с отдельной базой `peerflow_test`, поэтому ручная база
    `peerflow` не затрагивается: на ней можно спокойно вести свои проверки, пока
    идёт прогон.

    Удаляет строки из всех прикладных таблиц, но не трогает схему и таблицу
    миграций Flyway: после сброса сервер видит ту же версию схемы и не пытается
    накатывать миграции заново.

    Вместе с данными удаляет вложения прогона в `backend/storage-e2e`: файлы без
    строк в базе стали бы мусором. Обычный `backend/storage` ручного стенда
    остаётся на месте.

    Данные удаляются безвозвратно. Скрипт спрашивает подтверждение, если не
    передан -Force. Перед сбросом остановите сервер прогона: открытые файлы
    Windows не даст удалить.

.PARAMETER Force
    Не спрашивать подтверждение (для автоматического прогона).

.PARAMETER AllowMainDb
    Разрешает очистить базу, имя которой не оканчивается на `_test` — например,
    рабочую `peerflow`. Без этого скрипт откажется: прогон не должен стирать
    данные ручных проверок по опечатке в имени базы.

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/reset-db.ps1

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/reset-db.ps1 -Force
#>
[CmdletBinding()]
param(
    [switch]$Force,

    [switch]$AllowMainDb
)

$ErrorActionPreference = 'Stop'

$dbName = if ($env:PEERFLOW_E2E_DB_NAME) { $env:PEERFLOW_E2E_DB_NAME } else { 'peerflow_test' }
$dbUser = if ($env:PEERFLOW_DB_USER) { $env:PEERFLOW_DB_USER } else { 'usr' }
$dbPassword = if ($env:PEERFLOW_DB_PASSWORD) { $env:PEERFLOW_DB_PASSWORD } else { 'usr' }
$dbHost = if ($env:PEERFLOW_DB_HOST) { $env:PEERFLOW_DB_HOST } else { 'localhost' }
$dbPort = if ($env:PEERFLOW_DB_PORT) { $env:PEERFLOW_DB_PORT } else { '5432' }

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$storageRoot = Join-Path $repoRoot 'backend\storage-e2e'

if ($dbName -notlike '*_test' -and -not $AllowMainDb) {
    throw "База '$dbName' не похожа на тестовую: имя не оканчивается на '_test'. Прогон чистит только тестовую базу; если это осознанное решение, добавьте -AllowMainDb."
}

# psql не всегда в PATH: сначала ищем его рядом с установленным PostgreSQL.
$psqlCommand = Get-Command psql -ErrorAction SilentlyContinue
$psql = if ($psqlCommand) { $psqlCommand.Source } else { $null }
if (-not $psql) {
    $psql = Get-ChildItem 'C:\Program Files\PostgreSQL\*\bin\psql.exe' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $psql) {
    throw 'psql не найден. Установите PostgreSQL или добавьте его bin в PATH.'
}

# Прикладные таблицы в одном списке: порядок не важен из-за CASCADE.
$tables = @(
    'recognition_gift', 'recognition_account', 'reputation_ledger',
    'standing_complaint_vote', 'standing_complaint', 'standing_period',
    'standing_subscription',
    'report_comment_reaction', 'report_comment', 'report_reaction',
    'report', 'attachment', 'budget_expense',
    'closure_vote', 'candidate', 'candidacy', 'leader_mandate',
    'legitimacy_event',
    'subtask', 'task',
    'proposal_reaction', 'proposal_decision_vote', 'message_reaction',
    'message', 'proposal_poll_vote', 'proposal_poll_option', 'proposal_poll',
    'proposal_image', 'proposal',
    'join_vote', 'join_request',
    'app_user', 'community'
)

if (-not $Force) {
    $answer = Read-Host "Удалить все данные из БД '$dbName' на $dbHost`:$dbPort и вложения $storageRoot? [y/N]"
    if ($answer -notmatch '^(y|Y|да|Д)$') {
        Write-Host 'Отменено.'
        exit 0
    }
}

$env:PGPASSWORD = $dbPassword
try {
    # Схему создаёт Flyway при первом старте сервера. Если до этого ещё не
    # дошли, чистить нечего: TRUNCATE по несуществующей таблице был бы ошибкой.
    $existing = & $psql -U $dbUser -h $dbHost -p $dbPort -d $dbName -t -A -c `
        "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public';"
    if ($LASTEXITCODE -ne 0) {
        throw "psql завершился с кодом $LASTEXITCODE"
    }
    $present = $tables | Where-Object { $existing -contains $_ }
    if ($present.Count -eq 0) {
        Write-Host "В базе '$dbName' нет прикладных таблиц: схему ещё не накатывал Flyway. Чистить нечего."
        return
    }

    $list = ($present | ForEach-Object { "`"$_`"" }) -join ', '
    $sql = "TRUNCATE TABLE $list RESTART IDENTITY CASCADE;"
    & $psql -U $dbUser -h $dbHost -p $dbPort -d $dbName -v ON_ERROR_STOP=1 -c $sql
    if ($LASTEXITCODE -ne 0) {
        throw "psql завершился с кодом $LASTEXITCODE"
    }
    Write-Host "База '$dbName' очищена: $($present.Count) таблиц."
} finally {
    Remove-Item Env:\PGPASSWORD -ErrorAction SilentlyContinue
}

if (Test-Path $storageRoot) {
    try {
        Remove-Item -Recurse -Force $storageRoot
        Write-Host "Вложения прогона удалены: $storageRoot"
    } catch {
        throw "Не удалось удалить '$storageRoot' — вероятно, сервер прогона ещё запущен. Остановите его и повторите: $($_.Exception.Message)"
    }
} else {
    Write-Host 'Вложений прогона нет — удалять нечего.'
}
