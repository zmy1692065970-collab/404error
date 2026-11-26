# Dot-source this script to export the local connection settings into your shell.
[CmdletBinding()]
param(
    [string]$ToolRoot = (Join-Path $env:LOCALAPPDATA 'campus-trade-tools'),
    [string]$DataRoot = (Join-Path $env:LOCALAPPDATA 'campus-trade-demo')
)
$ErrorActionPreference = 'Stop'
$pgBin = Join-Path $ToolRoot 'pg16/bin'
$minioExe = Join-Path $ToolRoot 'minio/minio.exe'
foreach ($binary in @((Join-Path $pgBin 'initdb.exe'), (Join-Path $pgBin 'pg_ctl.exe'), $minioExe)) {
    if (!(Test-Path -LiteralPath $binary)) { throw "Missing $binary. Install PostgreSQL 16 and MinIO as described in README.md." }
}
New-Item -Type Directory -Force $DataRoot | Out-Null
$settingsFile = Join-Path $DataRoot 'settings.json'
function New-CampusSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
$pgData = Join-Path $DataRoot 'postgres'
if (!(Test-Path -LiteralPath $settingsFile)) {
    if ((Test-Path $pgData) -or (Test-Path (Join-Path $DataRoot 'objects'))) { throw 'Existing data found without settings.json. Restore its matching settings from backup.' }
    [ordered]@{
        DB_URL='jdbc:postgresql://127.0.0.1:55433/postgres'; DB_USER='campus'; DB_PASSWORD=(New-CampusSecret)
        APP_JWT_SECRET=(New-CampusSecret); CAMPUS_IDENTITY_KEY=(New-CampusSecret)
        MINIO_ACCESS_KEY='campus-local'; MINIO_SECRET_KEY=(New-CampusSecret); MINIO_ENDPOINT='http://127.0.0.1:19000'; MINIO_BUCKET='campus-trade'
    } | ConvertTo-Json | Set-Content -LiteralPath $settingsFile -Encoding ascii
}
$settings = Get-Content -Raw -LiteralPath $settingsFile | ConvertFrom-Json
# IDEA reads this file as environment variables for the Application run configuration.
$settings.PSObject.Properties | ForEach-Object { $_.Name + '=' + $_.Value } | Set-Content -LiteralPath (Join-Path $DataRoot 'idea.env') -Encoding ascii
foreach ($property in $settings.PSObject.Properties) { [Environment]::SetEnvironmentVariable($property.Name, $property.Value, 'Process') }
if (!(Test-Path (Join-Path $pgData 'PG_VERSION'))) {
    $passFile = Join-Path $DataRoot ('init-' + [guid]::NewGuid() + '.tmp')
    try {
        Set-Content -LiteralPath $passFile -Value $env:DB_PASSWORD -Encoding ascii
        & "$pgBin/initdb.exe" -D $pgData -U $env:DB_USER -A scram-sha-256 "--pwfile=$passFile" --encoding=UTF8 --locale=C
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL initialization failed.' }
    } finally { Remove-Item -LiteralPath $passFile -ErrorAction SilentlyContinue }
}
& "$pgBin/pg_ctl.exe" -D $pgData status *> $null
if ($LASTEXITCODE -ne 0) {
    # Wait for pg_ctl itself. The database server outlives this PowerShell session.
    $pgLog = Join-Path $DataRoot 'postgres.log'
    $pgStart = Start-Process "$pgBin/pg_ctl.exe" -WindowStyle Hidden -PassThru -ArgumentList @(
        '-D', ('"' + $pgData + '"'), '-l', ('"' + $pgLog + '"'),
        '-o', '"-h 127.0.0.1 -p 55433"', '-w', 'start'
    ) -RedirectStandardOutput (Join-Path $DataRoot 'pg_ctl.stdout.log') -RedirectStandardError (Join-Path $DataRoot 'pg_ctl.stderr.log')
    $pgStart.WaitForExit()
    if ($pgStart.ExitCode -ne 0) { throw 'PostgreSQL failed to start. See postgres.log and pg_ctl.stderr.log.' }
}
function Test-CampusMinio {
    try { return (Invoke-WebRequest -UseBasicParsing -TimeoutSec 2 -Uri "$env:MINIO_ENDPOINT/minio/health/ready").StatusCode -eq 200 } catch { return $false }
}
if (!(Test-CampusMinio)) {
    $env:MINIO_ROOT_USER = $env:MINIO_ACCESS_KEY
    $env:MINIO_ROOT_PASSWORD = $env:MINIO_SECRET_KEY
    $objectPath = Join-Path $DataRoot 'objects'
    $minioProcess = Start-Process $minioExe -WindowStyle Hidden -PassThru -ArgumentList @('server', ('"' + $objectPath + '"'), '--address', '127.0.0.1:19000', '--console-address', '127.0.0.1:19001') -RedirectStandardOutput (Join-Path $DataRoot 'minio.stdout.log') -RedirectStandardError (Join-Path $DataRoot 'minio.stderr.log')
    for ($retry=0; $retry -lt 25 -and !(Test-CampusMinio); $retry++) {
        if ($minioProcess.HasExited) { throw 'MinIO stopped. See minio.stderr.log.' }
        Start-Sleep -Milliseconds 400
    }
    if (!(Test-CampusMinio)) { throw 'MinIO readiness timed out.' }
}
Write-Host "PostgreSQL (55433) and MinIO (19000) ready. Local data: $DataRoot"
