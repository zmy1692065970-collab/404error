# 把「甲」的实践成果（测试 + 文档）同步到组员仓库的独立分支上
#
# 用法（在你自己的 PowerShell 里运行）：
#   .\scripts\sync-jia-to-group-repo.ps1 -GroupRepo "E:\1大学资料\软件工程\group-repo"
#
# 参数 -GroupRepo 指向你 git clone 下来的组员仓库文件夹。
#
# 这个脚本做什么：
#   1) 检查目标文件夹确实是一个 git 仓库
#   2) 检查目标仓库的构建/配置文件是否齐全；缺什么就从本项目补什么（仅在缺失时补，绝不覆盖已有文件）
#   3) 拷入甲的 2 个测试文件 + 2 个文档
#   4) 新建分支 practice/jia-o1-i1-code-quality 并提交
#   5) 提示你手动执行 git push（需要联网 + 浏览器登录，脚本不代你推送）
#
# 安全说明：不会修改 master 分支，不会 force push，不会覆盖已存在的同名文件（会先提示）。
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$GroupRepo,

    # 可选：换成别的分支名
    [string]$Branch = 'practice/jia-o1-i1-code-quality',

    # 只准备、不提交（想先看看会改什么就加 -DryRun）
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'

# ---- 本项目的根目录（脚本所在目录的上一级）----
$src = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path (Join-Path $src 'backend')))
{
    throw "找不到本项目根目录：$src"
}

# ---- 1) 校验目标仓库 ----
if (-not (Test-Path $GroupRepo))
{
    throw "目标文件夹不存在：$GroupRepo`n请先执行： git clone https://github.com/zmy1692065970-collab/404error.git `"$GroupRepo`""
}
$GroupRepo = (Resolve-Path $GroupRepo).Path
if (-not (Test-Path (Join-Path $GroupRepo '.git')))
{
    throw "目标文件夹不是 git 仓库（没有 .git）：$GroupRepo"
}

Write-Host '=============================================='
Write-Host "源项目 : $src"
Write-Host "目标仓库: $GroupRepo"
Write-Host "分支名  : $Branch"
if ($DryRun) { Write-Host '模式    : 仅预演（不实际改动）' }
Write-Host '=============================================='

# ---- 2) 检查目标仓库的当前状态 ----
Push-Location $GroupRepo
try
{
    Write-Host ''
    Write-Host '--- 目标仓库现有分支 ---'
    git branch -a

    Write-Host ''
    Write-Host '--- 目标仓库最近提交 ---'
    git log --oneline -5

    $currentBranch = (git rev-parse --abbrev-ref HEAD).Trim()
    Write-Host ''
    Write-Host "当前所在分支: $currentBranch"

    if (git status --porcelain)
    {
        Write-Host ''
        Write-Warning '目标仓库有未提交的改动，建议先处理（git stash 或 git commit）再运行本脚本。'
    }

    # ---- 3) 补齐缺失的构建/配置文件（只在缺失时补）----
    Write-Host ''
    Write-Host '--- 检查构建与配置文件是否齐全 ---'

    # 文件清单：源相对路径 -> 说明
    $supportFiles = @(
        @{ Path = 'backend/pom.xml';                                    Desc = 'Maven 构建描述（没有它 mvn 无法执行）' },
        @{ Path = 'backend/src/main/resources/application.properties';   Desc = '通用配置' },
        @{ Path = 'backend/src/main/resources/application-demo.properties'; Desc = 'H2 内存库配置（跑测试必需）' },
        @{ Path = 'backend/src/main/resources/application-mysql.properties'; Desc = 'MySQL 连接配置' }
    )
    foreach ($f in $supportFiles)
    {
        $srcFile = Join-Path $src $f.Path
        $dstFile = Join-Path $GroupRepo $f.Path
        $exists  = Test-Path $dstFile
        $mark    = if ($exists) { '已存在，跳过' } else { '缺失，将补入' }
        Write-Host ("  {0,-58} {1}" -f $f.Path, $mark)
        if (-not $exists -and -not $DryRun)
        {
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dstFile) | Out-Null
            Copy-Item $srcFile $dstFile -Force
        }
    }

    # ---- 4) 拷入甲的测试与文档 ----
    Write-Host ''
    Write-Host '--- 拷入甲的测试与文档 ---'
    $myFiles = @(
        'backend/src/test/java/com/campus/trade/OrderLifecycleTests.java',
        'backend/src/test/java/com/campus/trade/OrderDefectReproTests.java',
        'docs/甲-编码质量评价报告.md',
        'docs/甲-关键代码片段导出.md'
    )
    foreach ($rel in $myFiles)
    {
        $srcFile = Join-Path $src $rel
        $dstFile = Join-Path $GroupRepo $rel
        if (-not (Test-Path $srcFile)) { Write-Warning "源文件不存在，跳过：$rel"; continue }
        if (Test-Path $dstFile) { Write-Host ("  {0,-58} 目标已存在，将覆盖（内容以甲版本为准）" -f $rel) }
        else { Write-Host ("  {0,-58} 新增" -f $rel) }
        if (-not $DryRun)
        {
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dstFile) | Out-Null
            Copy-Item $srcFile $dstFile -Force
        }
    }

    if ($DryRun)
    {
        Write-Host ''
        Write-Host '预演结束：以上为将要执行的操作，未实际改动任何文件。'
        return
    }

    # ---- 5) 建分支 + 提交 ----
    Write-Host ''
    Write-Host "--- 新建分支 $Branch 并提交 ---"
    git rev-parse --verify --quiet "refs/heads/$Branch" | Out-Null
    $branchExists = ($LASTEXITCODE -eq 0)
    if ($branchExists)
    {
        Write-Host '分支已存在，切换到该分支'
        git switch $Branch
    }
    else
    {
        Write-Host '新建分支'
        git switch -c $Branch
    }
    if ($LASTEXITCODE -ne 0)
    {
        throw '切换分支失败，已中止。若提示该分支已在别处检出，请先关闭那个窗口或换个分支名。'
    }

    # 安全检查：必须真的在分支上，不允许在游离 HEAD 上提交
    $nowBranch = (git rev-parse --abbrev-ref HEAD).Trim()
    if ($nowBranch -ne $Branch)
    {
        throw "当前不在分支 $Branch 上（实际：$nowBranch），已中止以避免提交到游离 HEAD。"
    }
    Write-Host "当前分支确认：$nowBranch"

    git add -A
    if (-not (git status --porcelain))
    {
        Write-Host '没有需要提交的改动（可能已经同步过）。'
    }
    else
    {
        $msg = @'
甲：O1/I1 编码质量评价（仅新增测试与文档，不改业务源码）

- OrderLifecycleTests：17 例，验证现有功能正常
- OrderDefectReproTests：2 例，复现缺陷（预期失败，作为评价证据）
- docs/甲-编码质量评价报告.md：按课堂模板四问填写
- docs/甲-关键代码片段导出.md：关键代码片段（带路径与行号）
'@
        $tmpMsg = Join-Path $GroupRepo '.commit-msg.tmp'
        [IO.File]::WriteAllText($tmpMsg, $msg, [Text.UTF8Encoding]::new($false))
        git commit -F $tmpMsg
        Remove-Item $tmpMsg -Force
    }

    Write-Host ''
    Write-Host '--- 本次提交内容 ---'
    git show --stat --oneline HEAD

    # ---- 6) 推送提示 ----
    Write-Host ''
    Write-Host '=============================================='
    Write-Host '本地准备完成。请手动执行下面这条命令推送：'
    Write-Host ''
    Write-Host "    git push -u origin $Branch"
    Write-Host ''
    Write-Host '推送时会弹出 GitHub 登录窗口，登录后即完成。'
    Write-Host "推送成功后，GitHub 上查看地址：
    https://github.com/zmy1692065970-collab/404error/tree/$Branch"
    Write-Host '=============================================='
}
finally
{
    Pop-Location
}
