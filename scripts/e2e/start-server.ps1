<#
.SYNOPSIS
    Поднимает сервер для сквозного прогона: отдельная база, порт и вложения.

.DESCRIPTION
    Ручные проверки идут на обычном сервере (`:8080`, база `peerflow`), а прогон —
    на своём (`:8081`, база `peerflow_test`). Поэтому сброс тестовой базы не
    мешает ручному стенду, а прогон видит ровно своё сообщество: ни ваши данные,
    ни данные прогона не смешиваются.

    Параметры подключения передаются переменными окружения. Они приоритетнее
    `application.yml` и `application-local.yml`, поэтому скрипт не зависит от
    локального файла настроек и не переписывает его.

    Вложения прогона лежат отдельно (`backend/storage-e2e`): файлы отчётов и
    аватары не смешиваются с файлами ручного стенда, а сброс базы чистит только
    свой каталог.

    Скрипт работает на переднем плане: сервер живёт, пока открыт этот терминал,
    а Ctrl+C останавливает его.

    Перед первым запуском база `peerflow_test` должна существовать (создать её
    один раз: `CREATE DATABASE peerflow_test OWNER usr;`). Схему накатит Flyway
    при старте.

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/start-server.ps1

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/e2e/start-server.ps1 -Port 8082
#>
[CmdletBinding()]
param(
    [string]$DbName = $(if ($env:PEERFLOW_E2E_DB_NAME) { $env:PEERFLOW_E2E_DB_NAME } else { 'peerflow_test' }),
    [int]$Port = 8081,
    [string]$DbHost = $(if ($env:PEERFLOW_DB_HOST) { $env:PEERFLOW_DB_HOST } else { 'localhost' }),
    [string]$DbPort = $(if ($env:PEERFLOW_DB_PORT) { $env:PEERFLOW_DB_PORT } else { '5432' }),
    [string]$DbUser = $(if ($env:PEERFLOW_DB_USER) { $env:PEERFLOW_DB_USER } else { 'usr' }),
    [string]$DbPassword = $(if ($env:PEERFLOW_DB_PASSWORD) { $env:PEERFLOW_DB_PASSWORD } else { 'usr' })
)

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backend = Join-Path $repoRoot 'backend'

$env:PEERFLOW_DB_URL = "jdbc:postgresql://${DbHost}:${DbPort}/${DbName}"
$env:PEERFLOW_DB_USERNAME = $DbUser
$env:PEERFLOW_DB_PASSWORD = $DbPassword
$env:PEERFLOW_STORAGE_ROOT = 'storage-e2e'

Write-Host "PeerFlow e2e: http://localhost:$Port"
Write-Host "  база:      $DbName на $DbHost`:$DbPort (пользователь $DbUser)"
Write-Host "  вложения:  backend/storage-e2e"
Write-Host '  остановка: Ctrl+C'
Write-Host ''

Push-Location $backend
try {
    & .\gradlew.bat bootRun --args="--server.port=$Port"
} finally {
    Pop-Location
}
