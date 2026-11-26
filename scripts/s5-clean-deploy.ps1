# Windows single-node deployment and cold recovery rehearsal, using new disposable directories.
[CmdletBinding()]
param(
    [int]$Port = 0,
    [switch]$SkipTests,
    [switch]$SkipFrontend,
    [string]$Jar,
    [int]$StartupTimeoutSeconds = 120,
    [string]$ToolRoot = (Join-Path $env:LOCALAPPDATA 'campus-trade-tools'),
    [string]$WorkRoot = (Join-Path $env:TEMP ('campus recovery ' + [guid]::NewGuid().ToString('N')))
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$pgBin = Join-Path $ToolRoot 'pg16/bin'
$pgCtl = Join-Path $pgBin 'pg_ctl.exe'
$minioExe = Join-Path $ToolRoot 'minio/minio.exe'
if (!$Jar) {
    Push-Location (Join-Path $repo 'backend')
    $buildEnv = @{}
    try {
        # Use the embedded JUnit fixtures even if this shell previously ran start-services.
        foreach ($key in @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','RUN_MINIO_TEST','SPRING_PROFILES_ACTIVE')) {
            $buildEnv[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
            [Environment]::SetEnvironmentVariable($key,$null,'Process')
        }
        $mvnArgs = @('-ntp','package')
        if ($SkipTests) { $mvnArgs += '-DskipTests' }
        & mvn.cmd @mvnArgs
        if ($LASTEXITCODE) { throw 'Backend build failed.' }
    } finally {
        foreach ($key in $buildEnv.Keys) { [Environment]::SetEnvironmentVariable($key,$buildEnv[$key],'Process') }
        Pop-Location
    }
    $Jar = Join-Path $repo 'backend/target/campus-trade-0.1.0.jar'
}
$Jar = (Resolve-Path -LiteralPath $Jar).Path
if (!$SkipFrontend) {
    Push-Location (Join-Path $repo 'frontend')
    try {
        & pnpm.cmd install --frozen-lockfile
        if ($LASTEXITCODE) { throw 'Frontend dependency installation failed.' }
        & pnpm.cmd build
        if ($LASTEXITCODE) { throw 'Frontend build failed.' }
    } finally { Pop-Location }
}
$WorkRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($WorkRoot)
New-Item -Type Directory -Path $WorkRoot -ErrorAction Stop | Out-Null
$acl = Get-Acl -LiteralPath $WorkRoot
$acl.SetAccessRuleProtection($true,$false)
$acl.SetAccessRule([Security.AccessControl.FileSystemAccessRule]::new([Security.Principal.WindowsIdentity]::GetCurrent().User,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
Set-Acl -LiteralPath $WorkRoot -AclObject $acl
Write-Host "Rehearsal directory: $WorkRoot"
$ports = @()
try {
    foreach ($wanted in @($Port,0,0,0)) {
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$wanted)
        $listener.Start()
        $ports += $listener
    }
    $apiPort,$dbPort,$objectPort,$consolePort = @($ports | ForEach-Object {$_.LocalEndpoint.Port})
} finally { foreach ($listener in $ports) { $listener.Stop() } }
$source = Join-Path $WorkRoot 'source'
$recovered = Join-Path $WorkRoot 'recovered'
$backup = Join-Path $WorkRoot 'backup'
$expected = Join-Path $WorkRoot 'business-records.json'
$api = "http://127.0.0.1:$apiPort"
function Secret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
New-Item -Type Directory -Path $source | Out-Null
$config = [ordered]@{DB_URL="jdbc:postgresql://127.0.0.1:$dbPort/postgres";DB_USER='campus';DB_PASSWORD=(Secret); APP_JWT_SECRET=(Secret); CAMPUS_IDENTITY_KEY=(Secret);MINIO_ACCESS_KEY='campus-qa'; MINIO_SECRET_KEY=(Secret);MINIO_ENDPOINT="http://127.0.0.1:$objectPort";MINIO_BUCKET='campus-recovery'}
$config | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $source 'settings.json') -Encoding ascii
$pwfile = Join-Path $source 'init-password.tmp'
try {
    $config.DB_PASSWORD | Set-Content -LiteralPath $pwfile -Encoding ascii
    & (Join-Path $pgBin 'initdb.exe') -D (Join-Path $source 'postgres') -U campus -A scram-sha-256 "--pwfile=$pwfile" --encoding=UTF8 --locale=C | Out-Null
    if ($LASTEXITCODE) { throw 'initdb failed.' }
} finally { Remove-Item -LiteralPath $pwfile -ErrorAction SilentlyContinue }
function Wait-Ready($process, $url) {
    $deadline = [DateTime]::UtcNow.AddSeconds($StartupTimeoutSeconds)
    do {
        if ($process.HasExited) { throw "Service stopped before readiness. Check logs in $WorkRoot." }
        try { if ((Invoke-WebRequest -UseBasicParsing -Uri $url -TimeoutSec 2).StatusCode -eq 200) { return } } catch { }
        Start-Sleep -Milliseconds 350
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "Readiness timed out: $url"
}
function Run-Instance([string]$root,[string]$mode) {
    $settings = Get-Content -LiteralPath (Join-Path $root 'settings.json') -Raw | ConvertFrom-Json
    foreach ($property in $settings.PSObject.Properties) { [Environment]::SetEnvironmentVariable($property.Name,$property.Value,'Process') }
    $env:SPRING_DATASOURCE_URL=$settings.DB_URL
    $env:SPRING_DATASOURCE_USERNAME=$settings.DB_USER
    $env:SPRING_DATASOURCE_PASSWORD=$settings.DB_PASSWORD
    $env:MINIO_ROOT_USER=$settings.MINIO_ACCESS_KEY
    $env:MINIO_ROOT_PASSWORD=$settings.MINIO_SECRET_KEY
    $env:MINIO_PUBLIC_ENDPOINT=$settings.MINIO_ENDPOINT
    $pg = Join-Path $root 'postgres'
    $pgStarted = $false
    $app = $null
    $minio = $null
    try {
        $pgStart = Start-Process $pgCtl -WindowStyle Hidden -PassThru -ArgumentList @('-D',('"'+$pg+'"'),'-l',('"'+(Join-Path $root 'pg.log')+'"'),'-o',('"-h 127.0.0.1 -p '+$dbPort+'"'),'-w','start') -RedirectStandardOutput (Join-Path $root 'pgctl.log') -RedirectStandardError (Join-Path $root 'pgctl.err')
        $pgStart.WaitForExit()
        if ($pgStart.ExitCode) { throw 'PostgreSQL startup failed.' }
        $pgStarted=$true
        $minio = Start-Process $minioExe -ArgumentList @('server',('"'+(Join-Path $root 'objects')+'"'),'--address',"127.0.0.1:$objectPort",'--console-address',"127.0.0.1:$consolePort") -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $root 'minio.log') -RedirectStandardError (Join-Path $root 'minio.err')
        Wait-Ready $minio "$($settings.MINIO_ENDPOINT)/minio/health/ready"
        $app = Start-Process java -WindowStyle Hidden -PassThru -ArgumentList @('-jar',('"'+$Jar+'"'),'--spring.profiles.active=demo','--server.address=127.0.0.1',"--server.port=$apiPort") -RedirectStandardOutput (Join-Path $root 'api.log') -RedirectStandardError (Join-Path $root 'api.err')
        Wait-Ready $app "$api/api/health/ready"
        if ($mode -eq 'seed') {
            & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 's5-smoke.ps1') -BaseUrl $api -EvidenceDir (Join-Path $WorkRoot 'smoke')
            if ($LASTEXITCODE) { throw 'End-to-end smoke failed.' }
        }
        & node (Join-Path $PSScriptRoot 's5-recovery-probe.mjs') $mode $api $expected
        if ($LASTEXITCODE) { throw "Recovery probe failed ($mode)." }
    } finally {
        foreach ($process in @($app,$minio)) { if ($process -and !$process.HasExited) { $process.Kill(); $process.WaitForExit() } }
        if ($pgStarted) { & $pgCtl -D $pg -m fast -w stop; if ($LASTEXITCODE) { throw 'PostgreSQL shutdown failed.' } }
    }
}
$previousEnv = @{}
foreach ($key in (@($config.Keys) + @('SPRING_DATASOURCE_URL','SPRING_DATASOURCE_USERNAME','SPRING_DATASOURCE_PASSWORD','MINIO_ROOT_USER','MINIO_ROOT_PASSWORD','MINIO_PUBLIC_ENDPOINT'))) {
    $previousEnv[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
}
try {
    Run-Instance $source seed
    & (Join-Path $PSScriptRoot 's5-store-snapshot.ps1') -Mode Backup -DataRoot $source -BackupRoot $backup -ServicesStopped
    & (Join-Path $PSScriptRoot 's5-store-snapshot.ps1') -Mode Restore -DataRoot $recovered -BackupRoot $backup
    Run-Instance $recovered verify
    # Verify the restored database is at the highest version actually shipped in this JAR.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($Jar)
    try {
        $migrations = @($archive.Entries | ForEach-Object {
            if ($_.FullName -match '^BOOT-INF/classes/db/(?:migration/(?:common|postgresql)|history/team)/V(\d+)__') { [int]$Matches[1] }
        } | Sort-Object -Unique)
    } finally { $archive.Dispose() }
    $versionLine = Select-String -LiteralPath (Join-Path $recovered 'api.log') -Pattern 'Current version of schema "public": (\d+)' | Select-Object -Last 1
    if (!$versionLine -or !$migrations.Count -or [int]$versionLine.Matches[0].Groups[1].Value -ne $migrations[-1]) {
        throw 'Restored Flyway schema did not match the latest migration in the application JAR.'
    }
    $smokeFile = Get-ChildItem -LiteralPath (Join-Path $WorkRoot 'smoke') -Filter '*.json' | Select-Object -First 1
    $smoke = Get-Content -LiteralPath $smokeFile.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    $resultPath = "$expected.verified.json"
    $result = Get-Content -LiteralPath $resultPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $result | Add-Member -NotePropertyName runtime -NotePropertyValue ([ordered]@{
        jarSha256 = (Get-FileHash -LiteralPath $Jar -Algorithm SHA256).Hash
        postgres = [string](& (Join-Path $pgBin 'postgres.exe') --version)
        minio = [string](& $minioExe --version | Select-Object -First 1)
        jarMigrationVersions = $migrations
        restoredFlywayVersion = [int]$versionLine.Matches[0].Groups[1].Value
        smokePassed = $smoke.passed
        smokeTotal = $smoke.total
    })
    [IO.File]::WriteAllText($resultPath, ($result | ConvertTo-Json -Depth 12) + [Environment]::NewLine)
    Write-Host "Recovery passed. Business evidence: $expected.verified.json"
} finally {
    foreach ($key in $previousEnv.Keys) { [Environment]::SetEnvironmentVariable($key,$previousEnv[$key],'Process') }
}
