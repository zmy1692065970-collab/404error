# S5 数据库恢复（H2 文件库）：
#   把 s5-backup-db.ps1 产出的 SQL 恢复到**干净的数据目录**，然后逐表读回行数并写 manifest，
#   供 s5-clean-deploy.ps1 比对「备份前 = 恢复后」，作为 AT-12「备份恢复」证据。
#
# 用法：
#   .\scripts\s5-restore-db.ps1 -InFile .\evidence\s5\backup\s5-backup.sql
#   .\scripts\s5-restore-db.ps1 -DataDir .\backend\data\s5-restored -InFile ...\s5-backup.sql -H2Jar <h2.jar>
[CmdletBinding()]
param(
    # 恢复目标目录（不存在则创建；已有同名库文件会被删除，保证“恢复到干净环境”）
    [string]$DataDir,

    # 备份文件（必填）
    [Parameter(Mandatory = $true)]
    [string]$InFile,

    [string]$H2Jar,

    # H2 密码（默认空；有密码时必须显式传入）
    [string]$H2Password = ''
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $DataDir)
{
    $DataDir = Join-Path (Join-Path $repoRoot 'backend') 'data\s5-restored'
}
New-Item -ItemType Directory -Force -Path $DataDir | Out-Null

if (-not (Test-Path -LiteralPath $InFile))
{
    throw "Backup file not found: $InFile"
}

function Find-H2Jar
{
    if ($H2Jar)
    {
        if (-not (Test-Path -LiteralPath $H2Jar))
        {
            throw "H2 jar not found: $H2Jar"
        }
        return (Resolve-Path -LiteralPath $H2Jar).Path
    }
    $m2 = Join-Path $env:USERPROFILE '.m2\repository\com\h2database\h2'
    if (Test-Path -LiteralPath $m2)
    {
        $jar = Get-ChildItem -LiteralPath $m2 -Recurse -Filter 'h2-*.jar' |
            Where-Object { $_.Name -notmatch 'sources|javadoc' } |
            Sort-Object FullName -Descending |
            Select-Object -First 1
        if ($jar)
        {
            return $jar.FullName
        }
    }
    throw 'H2 jar not found. Pass -H2Jar <path-to-h2.jar>.'
}

$Jar = Find-H2Jar

# 干净环境：删掉目标目录里已有的库文件，确保是从零恢复
Get-ChildItem -LiteralPath $DataDir -Filter 'campus_trade*.db' -ErrorAction SilentlyContinue |
    ForEach-Object { Remove-Item -LiteralPath $_.FullName -Force; Write-Host "removed existing db file $($_.Name)" }

$jdbcUrl = "jdbc:h2:file:$($DataDir -replace '\\', '/')/campus_trade"
Write-Host "Restoring $InFile -> $jdbcUrl"

$runArgs = @('-Dfile.encoding=UTF-8', '-cp', $Jar, 'org.h2.tools.RunScript', '-url', $jdbcUrl, '-user', 'sa')
if ($H2Password) { $runArgs += @('-password', $H2Password) }
$runArgs += @('-script', $InFile, '-showResults')
& java @runArgs
if ($LASTEXITCODE -ne 0)
{
    throw "H2 RunScript restore failed with exit code $LASTEXITCODE"
}

# 逐表读回行数（恢复后与备份前比对）
$tables = @('item', 'order_ticket', 'notification', 'event_outbox', 'scheduled_task_log')
$counts = [ordered]@{}
foreach ($table in $tables)
{
    $shellArgs = @('-Dfile.encoding=UTF-8', '-cp', $Jar, 'org.h2.tools.Shell', '-url', $jdbcUrl, '-user', 'sa')
    if ($H2Password) { $shellArgs += @('-password', $H2Password) }
    $shellArgs += @('-sql', "select count(*) as c from $table")
    $output = & java @shellArgs 2>&1
    $line = @($output | Where-Object { $_ -match '^\s*\d+\s*$' } | Select-Object -Last 1)
    if ($line.Count -eq 0)
    {
        Write-Host "[WARN] table $table not readable after restore"
        $counts[$table] = -1
    }
    else
    {
        $counts[$table] = [int]$line[0].Trim()
    }
}

$manifest = [pscustomobject]@{
    timestamp = (Get-Date).ToString('s')
    jdbcUrl   = $jdbcUrl
    inFile    = (Resolve-Path -LiteralPath $InFile).Path
    dataDir   = (Resolve-Path -LiteralPath $DataDir).Path
    rowCounts = $counts
}
$manifestFile = [System.IO.Path]::ChangeExtension((Resolve-Path -LiteralPath $InFile).Path, '.restored.json')
$manifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $manifestFile -Encoding UTF8

Write-Host ''
Write-Host '=== RESTORE OK ==='
Write-Host "dataDir : $($manifest.dataDir)"
Write-Host "manifest: $manifestFile"
foreach ($key in $counts.Keys)
{
    Write-Host ("  {0,-20} {1}" -f $key, $counts[$key])
}
exit 0
