# S5 数据库备份（H2 文件库；MySQL 可选）：
#   用 H2 自带的 Script 工具把整库导出成可读 SQL，同时输出大小、SHA256 与关键表行数，
#   作为架构 §15.4「备份覆盖数据库……」和 AT-12「备份恢复」的证据。
#
# 用法（应用已停止，或库以 AUTO_SERVER=TRUE 打开时可直接热备）：
#   .\scripts\s5-backup-db.ps1                                  # 默认备份 backend\data\s5
#   .\scripts\s5-backup-db.ps1 -DataDir .\backend\data\s5 -OutFile .\evidence\s5\backup\s5-backup.sql
#   .\scripts\s5-backup-db.ps1 -Mode mysql -MySqlDatabase campus_trade -MySqlDumpPath C:\mysql\bin\mysqldump.exe
[CmdletBinding()]
param(
    # h2 = 本地文件库（默认，无需安装数据库）；mysql = 调用 mysqldump
    [ValidateSet('h2', 'mysql')]
    [string]$Mode = 'h2',

    # H2 数据目录（里面应有 campus_trade.mv.db）
    [string]$DataDir,

    # 备份输出文件
    [string]$OutFile,

    # 显式指定 H2 jar；不填则从本地 Maven 仓库自动查找
    [string]$H2Jar,

    # 覆盖 JDBC URL（例如 server 模式或另一份数据库）
    [string]$Url,

    # MySQL 模式参数
    [string]$MySqlDatabase = 'campus_trade',
    [string]$MySqlHost = 'localhost',
    [string]$MySqlPort = '3306',
    [string]$MySqlUser = 'root',
    [string]$MySqlPassword = '',
    [string]$MySqlDumpPath = 'mysqldump',

    # H2 密码（默认空；有密码时必须显式传入）
    [string]$H2Password = ''
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

if (-not $DataDir)
{
    $DataDir = Join-Path (Join-Path $repoRoot 'backend') 'data\s5'
}
if (-not $OutFile)
{
    $OutFile = Join-Path (Join-Path (Join-Path $repoRoot 'evidence') 's5\backup') 's5-backup.sql'
}
$outDir = Split-Path -Parent $OutFile
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'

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
    throw 'H2 jar not found. Pass -H2Jar <path-to-h2.jar> (it is already in the local Maven repository).'
}

# 读取关键表行数，作为恢复后的对照基线
function Get-RowCounts
{
    param([string]$JarPath, [string]$JdbcUrl)
    $tables = @('item', 'order_ticket', 'notification', 'event_outbox', 'scheduled_task_log')
    $counts = [ordered]@{}
    foreach ($table in $tables)
    {
        $sql = "select count(*) as c from $table"
        $shellArgs = @('-Dfile.encoding=UTF-8', '-cp', $JarPath, 'org.h2.tools.Shell', '-url', $JdbcUrl, '-user', 'sa')
        if ($H2Password)
        {
            $shellArgs += @('-password', $H2Password)
        }
        $shellArgs += @('-sql', $sql)
        $output = & java @shellArgs 2>&1
        $line = @($output | Where-Object { $_ -match '^\s*\d+\s*$' } | Select-Object -Last 1)
        if ($line.Count -eq 0)
        {
            $counts[$table] = -1
        }
        else
        {
            $counts[$table] = [int]$line[0].Trim()
        }
    }
    return $counts
}

if ($Mode -eq 'mysql')
{
    Write-Host "Backing up MySQL database '$MySqlDatabase' with $MySqlDumpPath ..."
    $args = @(
        "--host=$MySqlHost", "--port=$MySqlPort", "--user=$MySqlUser",
        '--single-transaction', '--routines', '--triggers', '--databases', $MySqlDatabase
    )
    if ($MySqlPassword)
    {
        $env:MYSQL_PWD = $MySqlPassword
    }
    & $MySqlDumpPath @args | Set-Content -LiteralPath $OutFile -Encoding UTF8
    if ($LASTEXITCODE -ne 0)
    {
        throw "mysqldump failed with exit code $LASTEXITCODE"
    }
    $mode = 'mysql'
    $jdbc = "jdbc:mysql://$MySqlHost`:$MySqlPort/$MySqlDatabase"
}
else
{
    $dbFile = Join-Path $DataDir 'campus_trade.mv.db'
    if (-not $Url -and -not (Test-Path -LiteralPath $dbFile))
    {
        throw "H2 database file not found: $dbFile. Start the backend with -DataDir first, or pass -Url."
    }
    if (-not $Url)
    {
        # AUTO_SERVER=TRUE 允许在应用运行期间热备（应用需以同样的 URL 参数启动）
        $Url = "jdbc:h2:file:$($DataDir -replace '\\', '/')/campus_trade;AUTO_SERVER=TRUE"
    }
    $Jar = Find-H2Jar
    Write-Host "Backing up H2 database: $Url"
    if (Test-Path -LiteralPath $OutFile)
    {
        Remove-Item -LiteralPath $OutFile -Force
    }
    # 注意：PowerShell 5.1 调本机程序时会把空字符串参数丢掉，若把 -password '' 写进命令，
    # 后面的 -script 会被当成 password 的值（H2 会报 Unsupported option）。所以密码为空时干脆不传该参数。
    $scriptArgs = @('-Dfile.encoding=UTF-8', '-cp', $Jar, 'org.h2.tools.Script', '-url', $Url, '-user', 'sa')
    if ($H2Password)
    {
        $scriptArgs += @('-password', $H2Password)
    }
    $scriptArgs += @('-script', $OutFile)
    & java @scriptArgs
    if ($LASTEXITCODE -ne 0)
    {
        throw "H2 Script backup failed with exit code $LASTEXITCODE"
    }
    $counts = Get-RowCounts -JarPath $Jar -JdbcUrl $Url
    $mode = 'h2'
    $jdbc = $Url
}

if (-not (Test-Path -LiteralPath $OutFile))
{
    throw "Backup file was not created: $OutFile"
}

$hash = (Get-FileHash -LiteralPath $OutFile -Algorithm SHA256).Hash
$size = (Get-Item -LiteralPath $OutFile).Length
$manifest = [pscustomobject]@{
    timestamp   = (Get-Date).ToString('s')
    mode        = $mode
    jdbcUrl     = $jdbc
    outFile     = (Resolve-Path -LiteralPath $OutFile).Path
    bytes       = $size
    sha256      = $hash
    rowCounts   = $counts
}
$manifestFile = [System.IO.Path]::ChangeExtension($OutFile, '.manifest.json')
$manifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $manifestFile -Encoding UTF8

Write-Host ''
Write-Host '=== BACKUP OK ==='
Write-Host "file    : $($manifest.outFile)"
Write-Host "bytes   : $size"
Write-Host "sha256  : $hash"
Write-Host "manifest: $manifestFile"
if ($counts)
{
    Write-Host 'rowCounts:'
    foreach ($key in $counts.Keys)
    {
        Write-Host ("  {0,-20} {1}" -f $key, $counts[$key])
    }
}
exit 0
