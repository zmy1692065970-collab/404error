[CmdletBinding()]
param(
    [string]$DbHost = $(if ($env:DB_HOST) { $env:DB_HOST } else { 'localhost' }),
    [int]$DbPort = $(if ($env:DB_PORT) { [int]$env:DB_PORT } else { 3306 }),
    [string]$DbName = $(if ($env:DB_NAME) { $env:DB_NAME } else { 'campus_trade' }),
    [string]$DbUser = $(if ($env:DB_USER) { $env:DB_USER } else { 'root' }),
    [string]$DbPassword = $(if ($env:DB_PASSWORD) { $env:DB_PASSWORD } else { 'change-me' }),
    [switch]$InstallFrontend
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $repoRoot 'backend'
$frontendRoot = Join-Path $repoRoot 'frontend'
$schemaFile = Join-Path $repoRoot 'database\init_schema.sql'
$migrationFile = Join-Path $repoRoot 'database\demo_migration.sql'

foreach ($tool in @('java', 'mvn', 'pnpm', 'mysql')) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        throw "$tool is required and must be available on PATH."
    }
}

Write-Host "Initializing MySQL database '$DbName' on $DbHost`:$DbPort..."
$mysqlArgs = @('--host', $DbHost, '--port', $DbPort, '--user', $DbUser, "--password=$DbPassword")
Get-Content -LiteralPath $schemaFile -Raw | & mysql @mysqlArgs
if ($LASTEXITCODE -ne 0) { throw 'init_schema.sql failed.' }
Get-Content -LiteralPath $migrationFile -Raw | & mysql @mysqlArgs
if ($LASTEXITCODE -ne 0) { throw 'demo_migration.sql failed.' }

if ($InstallFrontend -or -not (Test-Path (Join-Path $frontendRoot 'node_modules'))) {
    Push-Location $frontendRoot
    try { pnpm install } finally { Pop-Location }
}

$backendCommand = "`$env:DB_HOST='$DbHost'; `$env:DB_PORT='$DbPort'; `$env:DB_NAME='$DbName'; `$env:DB_USER='$DbUser'; `$env:DB_PASSWORD='$DbPassword'; Set-Location -LiteralPath '$backendRoot'; mvn package '-DskipTests'; if (`$LASTEXITCODE -ne 0) { exit `$LASTEXITCODE }; java -jar target/campus-trade-0.1.0.jar --spring.profiles.active=mysql"
$frontendCommand = "`$env:VITE_API_BASE='http://localhost:8080/api'; Set-Location -LiteralPath '$frontendRoot'; pnpm dev"
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $backendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $backendCommand) | Out-Null
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $frontendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $frontendCommand) | Out-Null

Write-Host 'Backend:  http://localhost:8080 (MySQL profile)'
Write-Host 'Frontend: http://localhost:5173'
Write-Host 'MySQL mode does not seed demo accounts automatically.'



