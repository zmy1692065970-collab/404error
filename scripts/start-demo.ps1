# 一键启动本地演示环境（H2 内存库，无需安装 MySQL）：
#   1) 检查 java / mvn / pnpm 是否可用；
#   2) 前端依赖缺失时安装；
#   3) 分别开两个窗口启动后端（mvn package + java -jar，demo profile）与前端（vite dev）。
# 用法：.\start-demo.ps1 [-InstallFrontend]
[CmdletBinding()]
param(
    [switch]$InstallFrontend
)

$ErrorActionPreference = 'Stop'
# 以脚本所在目录为基准推导仓库根目录，避免依赖当前工作目录
$repoRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $repoRoot 'backend'
$frontendRoot = Join-Path $repoRoot 'frontend'

# 启动前置条件检查：缺任何一个工具就直接报错退出，避免后面出现难懂的报错
if (-not (Get-Command java -ErrorAction SilentlyContinue))
    throw 'Java 17+ is required. Install Java and ensure java.exe is on PATH.'

if (-not (Get-Command mvn -ErrorAction SilentlyContinue))
    throw 'Maven is required. Install Maven and ensure mvn.cmd is on PATH.'

if (-not (Get-Command pnpm -ErrorAction SilentlyContinue))
    throw 'Node.js 20+ and pnpm 9+ are required. Install Node.js and ensure pnpm.cmd is on PATH.'

# 首次运行或显式指定 -InstallFrontend 时安装前端依赖
if ($InstallFrontend -or -not (Test-Path (Join-Path $frontendRoot 'node_modules')))
{
    Write-Host 'Installing frontend dependencies...'
    Push-Location $frontendRoot
    try
    {
        pnpm install
    }
    finally
    {
        Pop-Location
    }
}

# 后端命令：先打包（跳过测试）再以 demo profile 启动；
# 显式检查 $LASTEXITCODE，保证编译失败时不会去启动一个旧 jar。
$backendCommand = "Set-Location -LiteralPath '$backendRoot'; mvn package '-DskipTests'; if (`$LASTEXITCODE -ne 0) { exit `$LASTEXITCODE }; java -jar target/campus-trade-0.1.0.jar --spring.profiles.active=demo"
# 前端命令：把后端地址注入 VITE_API_BASE 后启动 Vite 开发服务器
$frontendCommand = "`$env:VITE_API_BASE='http://localhost:8080/api'; Set-Location -LiteralPath '$frontendRoot'; pnpm dev"
# 两个进程各自独立开窗口，关闭窗口即停止对应服务
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $backendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $backendCommand) | Out-Null
Start-Process -FilePath 'powershell.exe' -WorkingDirectory $frontendRoot -ArgumentList @('-NoExit', '-ExecutionPolicy', 'Bypass', '-Command', $frontendCommand) | Out-Null

Write-Host 'Backend:  http://localhost:8080 (H2 demo profile)'
Write-Host 'Frontend: http://localhost:5173'
Write-Host 'Close the two spawned PowerShell windows to stop the services.'