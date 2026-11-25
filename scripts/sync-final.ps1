# 把「陈贝贝」的最终成果同步到组员仓库的 practice/陈贝贝测试 分支
#
# 用法（在你自己的 PowerShell 里运行）：
#   powershell -ExecutionPolicy Bypass -File "scripts\sync-final.ps1" -GroupRepo "E:\1大学资料\软件工程\group-repo"
#
# 做的事情：
#   1) 切到 practice/陈贝贝测试（远端没有就从代码分支建）
#   2) 删掉分支上过时的文件：OrderDefectReproTests.java、docs/甲-*.md
#   3) 放入最终版：OrderLifecycleTests.java、OrderProbeTests.java、陈贝贝-...docx
#   4) 提交并推送（网络失败自动重试 3 次）
#   5) 打印分支最终文件清单，方便核对
param(
    [Parameter(Mandatory = $true)][string]$GroupRepo,
    [string]$Branch = 'practice/陈贝贝测试',
    [switch]$DryRun
)
$ErrorActionPreference = 'Continue'

$src = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path (Join-Path $src 'backend'))) { throw "找不到项目根目录：$src" }
if (-not (Test-Path $GroupRepo)) { throw "目标仓库不存在：$GroupRepo" }
$GroupRepo = (Resolve-Path $GroupRepo).Path
if (-not (Test-Path (Join-Path $GroupRepo '.git'))) { throw "不是 git 仓库：$GroupRepo" }

Write-Host '=============================================='
Write-Host "目标仓库 : $GroupRepo"
Write-Host "分支     : $Branch"
if ($DryRun) { Write-Host '模式     : 仅预演' }
Write-Host '=============================================='

Push-Location $GroupRepo
try
{
    # ---- 1) 拉取远端（失败可容忍）----
    Write-Host ''
    Write-Host '--- 同步远端信息 ---'
    $ok = $false
    for ($i = 1; $i -le 3; $i++)
    {
        git fetch origin --prune 2>$null
        if ($LASTEXITCODE -eq 0) { $ok = $true; break }
        Write-Host ("  第 {0} 次 fetch 失败，重试..." -f $i)
        Start-Sleep -Seconds 2
    }
    if ($ok) { Write-Host '  远端信息已更新' } else { Write-Warning '  fetch 失败，使用本地已有的远端引用继续' }

    # ---- 2) 切分支 ----
    Write-Host ''
    Write-Host '--- 切换到目标分支 ---'
    git rev-parse --verify --quiet $Branch | Out-Null
    if ($LASTEXITCODE -eq 0)
    {
        git switch $Branch
    }
    else
    {
        # 本地没有：先看远端有没有
        git rev-parse --verify --quiet "origin/$Branch" | Out-Null
        if ($LASTEXITCODE -eq 0) { git switch -c $Branch "origin/$Branch" }
        else { git switch -c $Branch origin/codex/campus-trade-v1 }
    }
    if ($LASTEXITCODE -ne 0) { throw '切换分支失败，请先手动处理工作区改动。' }

    # 校验是否真的在目标分支上。
    # 注意：这里用「提交哈希比对」而不是比较分支名字符串。
    # 因为分支名含中文时，git 的输出会被 core.quotepath 转义成 \351\231\210 这种形式，
    # PowerShell 读进来和原串对不上，会误判成"不在该分支"。
    $headSha = (git rev-parse HEAD).Trim()
    $branchSha = (git rev-parse $Branch).Trim()
    if ($LASTEXITCODE -ne 0) { throw "读取分支 $Branch 的提交失败，已中止。" }
    if ($headSha -ne $branchSha)
    {
        throw "HEAD 与 $Branch 指向不同提交（$headSha vs $branchSha），已中止以避免提交到别的分支。"
    }
    Write-Host "  当前分支已确认（HEAD=$($headSha.Substring(0,7))）"

    # ---- 3) 删除过时文件 ----
    Write-Host ''
    Write-Host '--- 清理过时文件 ---'
    $obsolete = @(
        'backend/src/test/java/com/campus/trade/OrderDefectReproTests.java',
        'docs/甲-编码质量评价报告.md',
        'docs/甲-关键代码片段导出.md'
    )
    foreach ($f in $obsolete)
    {
        if (Test-Path (Join-Path $GroupRepo ($f -replace '/', '\')))
        {
            Write-Host "  删除 $f"
            if (-not $DryRun) { git rm -f --ignore-unmatch $f 2>$null | Out-Null }
        }
        else
        {
            Write-Host "  已不存在 $f"
        }
    }

    # ---- 4) 放入最终文件 ----
    Write-Host ''
    Write-Host '--- 放入最终成果 ---'
    $files = @(
        @{ S = 'backend\src\test\java\com\campus\trade\OrderLifecycleTests.java'; D = 'backend/src/test/java/com/campus/trade/OrderLifecycleTests.java' },
        @{ S = 'backend\src\test\java\com\campus\trade\OrderProbeTests.java';     D = 'backend/src/test/java/com/campus/trade/OrderProbeTests.java' },
        @{ S = 'docs\陈贝贝-高质量编码评价能力课堂实践.docx';                      D = 'docs/陈贝贝-高质量编码评价能力课堂实践.docx' },
        @{ S = 'docs\陈贝贝-高质量编码评价能力课堂实践.md';                        D = 'docs/陈贝贝-高质量编码评价能力课堂实践.md' }
    )
    foreach ($f in $files)
    {
        $from = Join-Path $src $f.S
        $to = Join-Path $GroupRepo ($f.D -replace '/', '\')
        if (-not (Test-Path $from)) { throw "源文件不存在：$from" }
        if (-not $DryRun)
        {
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $to) -ErrorAction Stop | Out-Null
            Copy-Item $from $to -Force -ErrorAction Stop
            if (-not (Test-Path $to)) { throw "复制失败：$to" }
        }
        Write-Host "  $($f.D)"
    }

    if ($DryRun)
    {
        Write-Host ''
        Write-Host '预演结束，未做任何改动。'
        return
    }

    # ---- 5) 提交 ----
    Write-Host ''
    Write-Host '--- 提交 ---'
    git add -A
    if (-not (git status --porcelain))
    {
        Write-Host '  没有需要提交的改动（分支已是最新）。'
    }
    else
    {
        $msg = @'
docs: 同步最终版评价单与探针测试

- 新增 OrderProbeTests（4 条取证探针）
- 更新评价单为最终版（陈贝贝 246003515）
- 移除过时的 OrderDefectReproTests 与甲-* 文档
- 未修改任何业务源码
'@
        $tmp = Join-Path $GroupRepo '.cm.tmp'
        [IO.File]::WriteAllText($tmp, $msg, [Text.UTF8Encoding]::new($false))
        git commit -F $tmp
        Remove-Item $tmp -Force
    }

    # ---- 6) 推送（带重试）----
    Write-Host ''
    Write-Host '--- 推送 ---'
    $pushed = $false
    for ($i = 1; $i -le 3; $i++)
    {
        git push -u origin $Branch
        if ($LASTEXITCODE -eq 0) { $pushed = $true; break }
        Write-Host ("  第 {0} 次推送失败，3 秒后重试..." -f $i)
        Start-Sleep -Seconds 3
    }
    if ($pushed) { Write-Host '  推送成功' }
    else { Write-Warning ("  推送三次均失败。本地已提交，网络恢复后手动执行： git push -u origin {0}" -f $Branch) }

    # ---- 7) 最终清单 ----
    Write-Host ''
    Write-Host '=============================================='
    Write-Host '分支上的测试与文档：'
    $prefixes = "OrderLifecycleTests|OrderProbeTests|OrderDefectReproTests|\.docx$|\.md$|^docs/"
    git -c core.quotepath=false ls-tree -r --name-only HEAD | Select-String $prefixes | ForEach-Object { Write-Host ('  ' + $_.Line) }
    Write-Host ''
    Write-Host '最近一次提交：'
    git log --oneline -1
    Write-Host '=============================================='
}
finally
{
    Pop-Location
}
