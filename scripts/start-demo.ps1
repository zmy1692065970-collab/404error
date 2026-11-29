[CmdletBinding()]
param([switch]$InstallFrontend, [int]$ApiPort = 8081, [int]$FrontendPort = 5173)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$frontendRoot = Join-Path $repoRoot 'frontend'
$backendRoot = Join-Path $repoRoot 'backend'
foreach ($tool in @('java', 'mvn', 'pnpm')) {
    if (!(Get-Command $tool -ErrorAction SilentlyContinue)) { throw "$tool must be on PATH." }
}
foreach ($port in @($ApiPort, $FrontendPort)) {
    if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $port is already in use. Stop its service or supply -ApiPort and -FrontendPort."
    }
}
. (Join-Path $PSScriptRoot 'start-services.ps1')
$env:VITE_API_BASE = "http://127.0.0.1:$ApiPort/api"
if ($InstallFrontend -or !(Test-Path (Join-Path $frontendRoot 'node_modules'))) {
    Push-Location $frontendRoot
    try {
        pnpm.cmd install --frozen-lockfile
        if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
    } finally { Pop-Location }
}
Push-Location $backendRoot
try {
    mvn.cmd -ntp clean package '-DskipTests'
    if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
    $vite = Start-Job -ArgumentList $frontendRoot,$FrontendPort,$env:VITE_API_BASE -ScriptBlock {
        param($path,$port,$base)
        Set-Location -LiteralPath $path
        $env:VITE_API_BASE = $base
        pnpm.cmd dev --port $port --strictPort
    }
    try {
        Write-Host "Frontend http://localhost:$FrontendPort ; API http://127.0.0.1:$ApiPort/api"
        java -jar target/campus-trade-0.1.0.jar '--spring.profiles.active=demo' '--server.address=127.0.0.1' "--server.port=$ApiPort"
        if ($LASTEXITCODE -ne 0) { throw 'Backend stopped with an error.' }
    } finally { Stop-Job $vite; Receive-Job $vite; Remove-Job $vite }
} finally { Pop-Location }
