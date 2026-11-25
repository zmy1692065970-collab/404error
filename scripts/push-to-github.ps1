# 推送到 GitHub：把本组项目 + 实践分支上传
# 用法：.\push-to-github.ps1 -RepoUrl https://github.com/用户名/仓库名.git
#
# 做的事：
#   1) 配置 origin 远程地址
#   2) 推送 master（原始代码基线）
#   3) 推送 practice/jia-o1-i1-code-quality（实践分支）
[CmdletBinding()]
param(
    # 你的 GitHub 仓库地址，形如 https://github.com/xxx/campus-trade.git
    [Parameter(Mandatory = $true)]
    [string]$RepoUrl,

    # 远程名，默认 origin
    [string]$Remote = 'origin'
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

Write-Host "仓库根目录: $repoRoot"

# 1) 确认是 git 仓库
if (-not (Test-Path (Join-Path $repoRoot '.git')))
{
    throw '当前目录不是 git 仓库。'
}

# 2) 配置远程地址（已存在则更新）
$existing = git remote 2>$null
if ($existing -contains $Remote)
{
    Write-Host "更新远程 $Remote 地址 -> $RepoUrl"
    git remote set-url $Remote $RepoUrl
}
else
{
    Write-Host "添加远程 $Remote -> $RepoUrl"
    git remote add $Remote $RepoUrl
}
git remote -v

# 3) 推送 master（基线 / 原始代码）
Write-Host ''
Write-Host '=== 推送 master（原始代码基线） ==='
Write-Host '首次推送如果弹出 GitHub 登录窗口，请按提示在浏览器里完成登录。'
git push -u $Remote master

# 4) 推送实践分支
Write-Host ''
Write-Host '=== 推送 practice/jia-o1-i1-code-quality（实践分支） ==='
git push -u $Remote practice/jia-o1-i1-code-quality

# 5) 结果
Write-Host ''
Write-Host '=== 完成 ==='
Write-Host "分支列表："
git branch -vv
Write-Host ''
Write-Host "GitHub 上查看实践分支的地址（把 <user>/<repo> 换成你的）："
Write-Host "  $($RepoUrl -replace '\.git$','')/tree/practice/jia-o1-i1-code-quality"
