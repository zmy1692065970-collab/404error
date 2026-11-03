[CmdletBinding()]
param(
    [switch]$InstallFrontend
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $repoRoot 'backend'
$frontendRoot = Join-Path $repoRoot 'frontend'

if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    throw 'Java 17+ is required. Install Java and ensure java.exe is on PATH.'
}
if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
    throw 'Maven is required. Install Maven and ensure mvn.cmd is on PATH.'
}
if (-not (Get-Command pnpm -ErrorAction SilentlyContinue)) {
    throw 'Node.js 20+ and pnpm 9+ are required. Install Node.js and ensure pnpm.cmd is on PATH.'
}

if ($InstallFrontend -or -not (Test-Path (Join-Path $frontendRoot 'node_modules'))) {
    Write-Host 'Installing frontend dependencies...'
    Push-Location $frontendRoot
    try { pnpm install } finally { Pop-Location }
}

$backendCommand = "Set-Location -LiteralPath '$backendRoot'; mvn package '-DskipTests'; if (`$LASTEXITCODE -ne 0) { exit `$LASTEXITCODE }; java -jar target/campus-trade-0.1.0.jar --spring.profiles.active=demo"
$frontendCommand = "`$env:VITE_API_BASE='http://localhost:8080/api'; Set-Location -LiteralPath '$frontendRoot'; pnpm dev"
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $backendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $backendCommand) | Out-Null
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $frontendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $frontendCommand) | Out-Null

Write-Host 'Backend:  http://localhost:8080 (H2 demo profile)'
Write-Host 'Frontend: http://localhost:5173'
Write-Host 'Close the two spawned PowerShell windows to stop the services.'


