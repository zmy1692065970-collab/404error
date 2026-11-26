# S5 干净环境部署 + 全链路验收（TC-部署-01 / AT-12）：
#   1) 清空构建产物与本地数据目录（模拟“无容器、无数据卷的干净状态”）；
#   2) 构建后端（默认跑全部测试）与前端（有 node_modules 时）；
#   3) 用 demo profile + H2 文件库启动后端，等待 /api/health/ready；
#   4) 跑 scripts/s5-smoke.ps1 全链路冒烟；
#   5) 停止应用，做一次备份 → 恢复到干净目录 → 比对关键表行数；
#   6) 汇总写入 evidence/s5/deploy/，失败以非零退出码结束。
#
# 用法：
#   .\scripts\s5-clean-deploy.ps1                     # 全流程（含 mvn test）
#   .\scripts\s5-clean-deploy.ps1 -SkipTests          # 跳过测试，只验证启动与冒烟
#   .\scripts\s5-clean-deploy.ps1 -Port 8081 -KeepRunning
[CmdletBinding()]
param(
    [int]$Port = 8080,
    [switch]$SkipTests,
    [switch]$SkipFrontend,
    [switch]$KeepRunning,
    [int]$StartupTimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $repoRoot 'backend'
$frontendRoot = Join-Path $repoRoot 'frontend'
$dataDir = Join-Path $backendRoot 'data\s5'
$restoreDir = Join-Path $backendRoot 'data\s5-restored'
$evidenceDir = Join-Path (Join-Path $repoRoot 'evidence') 's5\deploy'
$backupDir = Join-Path (Join-Path $repoRoot 'evidence') 's5\backup'
New-Item -ItemType Directory -Force -Path $evidenceDir, $backupDir | Out-Null

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$deployLog = Join-Path $evidenceDir "deploy-$stamp.log"
$script:failures = 0

function Write-Step
{
    param([string]$Text)
    $line = "$(Get-Date -Format 'HH:mm:ss') $Text"
    Write-Host $line
    Add-Content -LiteralPath $deployLog -Value $line -Encoding UTF8
}

function Assert-True
{
    param([bool]$Condition, [string]$Name, [string]$Detail)
    if ($Condition)
    {
        Write-Step "[PASS] $Name $Detail"
    }
    else
    {
        $script:failures++
        Write-Step "[FAIL] $Name $Detail"
    }
}

Write-Step "S5 clean deploy starting (port=$Port, skipTests=$SkipTests, skipFrontend=$SkipFrontend)"

# ---------- 1. 清理：从干净状态开始 ----------
Write-Step '--- 1) clean workspace state ---'
foreach ($path in @((Join-Path $backendRoot 'target'), (Join-Path $frontendRoot 'dist'), $dataDir, $restoreDir))
{
    if (Test-Path -LiteralPath $path)
    {
        Remove-Item -LiteralPath $path -Recurse -Force
        Write-Step "removed $path"
    }
}
Assert-True (-not (Test-Path -LiteralPath (Join-Path $backendRoot 'target'))) 'clean.target-removed' 'target directory removed'

# ---------- 2. 后端构建（含测试） ----------
# 注意：离线仓库里没有 maven-clean-plugin，因此这里不调用 clean；第 1 步已经手工删除 target/，
# 效果与 clean 等价。联网环境也可以自行改成 `mvn clean package`。
Write-Step '--- 2) build backend (mvn package) ---'
Push-Location $backendRoot
try
{
    if ($SkipTests)
    {
        $buildOut = & cmd /c "mvn -o package -DskipTests 2>&1"
    }
    else
    {
        $buildOut = & cmd /c "mvn -o package 2>&1"
    }
    $buildExit = $LASTEXITCODE
    $buildOut | Add-Content -LiteralPath (Join-Path $evidenceDir "mvn-build-$stamp.log") -Encoding UTF8
}
finally
{
    Pop-Location
}
$testsLine = @($buildOut | Where-Object { $_ -match 'Tests run:.*Failures' } | Select-Object -Last 1)
Write-Step ("build exit=$buildExit; " + ($testsLine -join ' '))
Assert-True ($buildExit -eq 0) 'build.backend' "mvn package exit=$buildExit"
$jar = Join-Path $backendRoot 'target\campus-trade-0.1.0.jar'
Assert-True (Test-Path -LiteralPath $jar) 'build.jar' $jar
if ($buildExit -ne 0 -or -not (Test-Path -LiteralPath $jar))
{
    Write-Step 'backend build failed, aborting deployment rehearsal'
    exit 1
}

# ---------- 3. 前端构建（有依赖时） ----------
if (-not $SkipFrontend)
{
    Write-Step '--- 3) build frontend ---'
    if (-not (Test-Path -LiteralPath (Join-Path $frontendRoot 'node_modules')))
    {
        Write-Step '[SKIP] frontend node_modules missing; run "pnpm install" in frontend/ first (offline install needs a local store)'
    }
    else
    {
        Push-Location $frontendRoot
        try
        {
            $frontOut = & cmd /c "pnpm build 2>&1"
            $frontExit = $LASTEXITCODE
        }
        finally
        {
            Pop-Location
        }
        $frontOut | Add-Content -LiteralPath (Join-Path $evidenceDir "frontend-build-$stamp.log") -Encoding UTF8
        Assert-True ($frontExit -eq 0) 'build.frontend' "pnpm build exit=$frontExit"
        Assert-True (Test-Path -LiteralPath (Join-Path $frontendRoot 'dist\index.html')) 'build.frontend.dist' 'dist/index.html exists'
    }
}

# ---------- 4. 启动（干净数据目录 + 文件型 H2，便于备份恢复演练） ----------
Write-Step '--- 4) start backend on empty data directory ---'
New-Item -ItemType Directory -Force -Path $dataDir | Out-Null
$jdbcUrl = "jdbc:h2:file:$($dataDir -replace '\\', '/')/campus_trade;AUTO_SERVER=TRUE"
$appLog = Join-Path $evidenceDir "app-$stamp.log"
$arguments = @(
    "-jar", $jar,
    "--spring.profiles.active=demo",
    "--server.port=$Port",
    "--spring.datasource.url=$jdbcUrl",
    "--spring.jpa.hibernate.ddl-auto=update"
)
$process = Start-Process -FilePath 'java' -ArgumentList $arguments -RedirectStandardOutput $appLog -RedirectStandardError "$appLog.err" -PassThru -WindowStyle Hidden
Write-Step "started java pid=$($process.Id) log=$appLog"

$baseUrl = "http://localhost:$Port"
$ready = $false
$deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
while ((Get-Date) -lt $deadline)
{
    if ($process.HasExited)
    {
        Write-Step "process exited early with code $($process.ExitCode)"
        break
    }
    try
    {
        $probe = Invoke-RestMethod -Method Get -Uri "$baseUrl/api/health/ready" -TimeoutSec 3
        if ($probe.status -eq 'UP')
        {
            $ready = $true
            break
        }
    }
    catch
    {
        Start-Sleep -Milliseconds 700
    }
}
Assert-True $ready 'deploy.ready' "$baseUrl/api/health/ready status=UP"
if (-not $ready)
{
    if (-not $process.HasExited)
    {
        Stop-Process -Id $process.Id -Force
    }
    Write-Step 'deployment rehearsal aborted: application did not become ready'
    exit 1
}
$info = Invoke-RestMethod -Method Get -Uri "$baseUrl/api/health/info" -TimeoutSec 5
Write-Step "deploy info: version=$($info.version) profiles=$($info.profiles) channel=$($info.notification.channel) backoff=$($info.notification.backoffMinutes)"

# ---------- 5. 全链路冒烟 ----------
Write-Step '--- 5) end-to-end smoke ---'
$smokeOut = & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 's5-smoke.ps1') -BaseUrl $baseUrl 2>&1
$smokeExit = $LASTEXITCODE
$smokeOut | ForEach-Object { Write-Step "  $_" }
Assert-True ($smokeExit -eq 0) 'deploy.smoke' "s5-smoke.ps1 exit=$smokeExit"

# ---------- 6. 停止应用、备份、恢复到干净目录 ----------
Write-Step '--- 6) stop app, backup, restore into clean directory ---'
if (-not $KeepRunning)
{
    if (-not $process.HasExited)
    {
        Stop-Process -Id $process.Id -Force
        $process.WaitForExit(15000) | Out-Null
    }
    Start-Sleep -Seconds 2
    Write-Step 'application stopped'
}

$backupFile = Join-Path $backupDir "s5-$stamp.sql"
$backupOut = & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 's5-backup-db.ps1') -DataDir $dataDir -OutFile $backupFile 2>&1
$backupExit = $LASTEXITCODE
$backupOut | ForEach-Object { Write-Step "  $_" }
Assert-True ($backupExit -eq 0) 'deploy.backup' "s5-backup-db.ps1 exit=$backupExit file=$backupFile"

$restoreOut = & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 's5-restore-db.ps1') -DataDir $restoreDir -InFile $backupFile 2>&1
$restoreExit = $LASTEXITCODE
$restoreOut | ForEach-Object { Write-Step "  $_" }
Assert-True ($restoreExit -eq 0) 'deploy.restore' "s5-restore-db.ps1 exit=$restoreExit dir=$restoreDir"

# 比对备份清单与恢复后行数
$manifestFile = [System.IO.Path]::ChangeExtension($backupFile, '.manifest.json')
$restoreManifest = [System.IO.Path]::ChangeExtension($backupFile, '.restored.json')
if ((Test-Path -LiteralPath $manifestFile) -and (Test-Path -LiteralPath $restoreManifest))
{
    $before = Get-Content -LiteralPath $manifestFile -Raw | ConvertFrom-Json
    $after = Get-Content -LiteralPath $restoreManifest -Raw | ConvertFrom-Json
    $mismatch = @()
    foreach ($table in @('item', 'order_ticket', 'notification', 'event_outbox', 'scheduled_task_log'))
    {
        $b = $before.rowCounts.$table
        $a = $after.rowCounts.$table
        if ($null -eq $b) { continue }
        if ($b -ne $a) { $mismatch += "$table($b->$a)" }
    }
    Assert-True ($mismatch.Count -eq 0) 'deploy.restore.rowcounts' ("mismatch=" + ($mismatch -join ',') + " (empty means identical)")
}
else
{
    Write-Step '[SKIP] manifest comparison skipped (manifest files missing)'
}

# ---------- 7. 汇总 ----------
$summary = [pscustomobject]@{
    timestamp  = (Get-Date).ToString('s')
    port       = $Port
    skipTests  = [bool]$SkipTests
    jdbcUrl    = $jdbcUrl
    jarBytes   = (Get-Item -LiteralPath $jar).Length
    backupFile = $backupFile
    restoreDir = $restoreDir
    failures   = $script:failures
    log        = $deployLog
}
$summaryFile = Join-Path $evidenceDir "deploy-$stamp.json"
$summary | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $summaryFile -Encoding UTF8

Write-Step "==================== DEPLOY SUMMARY: failures=$($script:failures) ===================="
Write-Step "log: $deployLog"
Write-Step "json: $summaryFile"

if ($script:failures -gt 0)
{
    exit 1
}
exit 0
