# Offline, Windows single-node PostgreSQL 16 and MinIO snapshot. Never stops services.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Backup','Restore')][string]$Mode,
    [Parameter(Mandatory)][string]$DataRoot,
    [Parameter(Mandatory)][string]$BackupRoot,
    [switch]$ServicesStopped
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
function FullPath([string]$name) {
    return $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($name).TrimEnd('\')
}
$data = FullPath $DataRoot
$backup = FullPath $BackupRoot
if (($data+'\').StartsWith($backup+'\',[StringComparison]::OrdinalIgnoreCase) -or ($backup+'\').StartsWith($data+'\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Data and backup directories must be separate.' }
function Assert-Layout([string]$root) {
    foreach ($entry in @('settings.json','postgres/PG_VERSION','objects/.minio.sys/format.json')) {
        if (!(Test-Path -LiteralPath (Join-Path $root $entry) -PathType Leaf)) { throw "Missing required file $entry" }
    }
    if ((Get-Content -LiteralPath (Join-Path $root 'postgres/PG_VERSION') -Raw).Trim() -ne '16') { throw 'Expected a PostgreSQL 16 cluster.' }
    if (Test-Path -LiteralPath (Join-Path $root 'postgres/postmaster.pid')) { throw 'PostgreSQL must be cleanly shut down.' }
    $config = Get-Content -Raw -LiteralPath (Join-Path $root 'settings.json') | ConvertFrom-Json
    foreach ($key in @('DB_URL','DB_USER','DB_PASSWORD','APP_JWT_SECRET','CAMPUS_IDENTITY_KEY','MINIO_ACCESS_KEY','MINIO_SECRET_KEY','MINIO_ENDPOINT','MINIO_BUCKET')) {
        if (![string]$config.$key) { throw "Missing setting $key" }
    }
}
$files = @('postgres.zip','objects.zip','settings.json')
if ($Mode -eq 'Backup') {
    if (!$ServicesStopped) { throw 'Stop the application, PostgreSQL and MinIO, then pass -ServicesStopped.' }
    Assert-Layout $data
    $objectPath = Join-Path $data 'objects'
    foreach ($process in (Get-CimInstance Win32_Process -Filter "Name='minio.exe'")) {
        if (!$process.CommandLine -or $process.CommandLine.Replace('/','\').IndexOf($objectPath,[StringComparison]::OrdinalIgnoreCase) -ge 0) { throw 'MinIO is running with this store or its path could not be verified.' }
    }
    # Links (including external tablespaces and WAL) require a different backup procedure.
    foreach ($entry in @('settings.json','postgres','objects')) {
        $src = Get-Item -LiteralPath (Join-Path $data $entry) -Force
        if (($src.Attributes -band [IO.FileAttributes]::ReparsePoint) -or ($src.PSIsContainer -and (Get-ChildItem -LiteralPath $src.FullName -Force -Recurse -Attributes ReparsePoint | Select-Object -First 1))) { throw 'Linked data is unsupported.' }
    }
    $destination = $backup
} else {
    $manifest = Get-Content -Raw -LiteralPath (Join-Path $backup 'manifest.json') | ConvertFrom-Json
    if ($manifest.format -ne 'campus-windows-single-node-v1') { throw 'Unknown snapshot format.' }
    foreach ($name in $files) {
        if ((Get-FileHash -LiteralPath (Join-Path $backup $name)).Hash -ne $manifest.sha256.$name) { throw "Checksum mismatch: $name" }
    }
    $destination = $data
}
if (Test-Path -LiteralPath $destination) { throw 'Destination already exists. Choose a new directory.' }
$parent = Split-Path -Parent $destination
if (!(Test-Path -LiteralPath $parent -PathType Container)) { throw 'Destination parent must exist.' }
$stage = Join-Path $parent ('.campus-snapshot-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage -ErrorAction Stop | Out-Null
try {
    $acl = Get-Acl -LiteralPath $stage
    $acl.SetAccessRuleProtection($true,$false)
    $owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl.SetAccessRule([Security.AccessControl.FileSystemAccessRule]::new($owner,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
    Set-Acl -LiteralPath $stage -AclObject $acl
    if ($Mode -eq 'Backup') {
        foreach ($name in @('postgres','objects')) {
            [IO.Compression.ZipFile]::CreateFromDirectory((Join-Path $data $name),(Join-Path $stage "$name.zip"),[IO.Compression.CompressionLevel]::Fastest,$false)
        }
        [IO.File]::Copy((Join-Path $data 'settings.json'),(Join-Path $stage 'settings.json'))
        $hashes = [ordered]@{}
        foreach ($name in $files) { $hashes[$name] = (Get-FileHash -LiteralPath (Join-Path $stage $name)).Hash }
        @{ format='campus-windows-single-node-v1'; createdUtc=[DateTime]::UtcNow.ToString('o'); sha256=$hashes } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $stage 'manifest.json') -Encoding ascii
    } else {
        foreach ($name in @('postgres','objects')) {
            [IO.Compression.ZipFile]::ExtractToDirectory((Join-Path $backup "$name.zip"),(Join-Path $stage $name))
        }
        [IO.File]::Copy((Join-Path $backup 'settings.json'),(Join-Path $stage 'settings.json'))
        Assert-Layout $stage
    }
    [IO.Directory]::Move($stage,$destination)
    Write-Host "$Mode completed: $destination"
} finally {
    if ((Split-Path -Parent $stage) -eq $parent -and (Split-Path -Leaf $stage) -match '^\.campus-snapshot-[0-9a-f]{32}$' -and (Test-Path -LiteralPath $stage)) { Remove-Item -LiteralPath $stage -Recurse -Force }
}
