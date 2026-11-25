# 重建「陈贝贝」的实践分支：按组内约定放到正确目录，并删除上一版错误分支
#
# 用法（在你自己的 PowerShell 里运行）：
#   powershell -ExecutionPolicy Bypass -File "scripts\rebuild-practice-branch.ps1" -GroupRepo "E:\1大学资料\软件工程\group-repo"
#
# 如果你想先看看会做什么、不实际执行，加 -DryRun：
#   ... -GroupRepo "..." -DryRun
#
# 它会做这些事：
#   1) 拉取远端最新分支
#   2) 自动找一个「包含 OrderService.java」的基准分支（优先队友的测试分支）
#   3) 从该基准建出分支 practice/陈贝贝测试
#   4) 按源码所在位置，把测试放到与之对应的 src/test/java 下
#   5) 按仓库里实际存在的文档目录名放文档（文档/ 或 docs/）
#   6) 提交并推送
#   7) 删除上一次误建的 practice/jia-o1-i1-code-quality 分支（本地+远端）
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$GroupRepo,

    [string]$NewBranch = 'practice/陈贝贝测试',
    [string]$OldBranch = 'practice/jia-o1-i1-code-quality',

    [switch]$DryRun
)

# 注意：这里必须是 Continue，不能用 Stop。
# 原因：Windows PowerShell 5.1 中，原生命令（git）只要往 stderr 写内容，
# 在 Stop 模式下就会抛出 NativeCommandError 直接中断脚本，
# 而 git 的网络报错、"remote:" 提示等都走 stderr，会导致容错逻辑根本没机会执行。
# 因此所有关键命令后面都显式检查 $LASTEXITCODE 并用 throw 报告失败。
$ErrorActionPreference = 'Continue'

$src = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path (Join-Path $src 'backend'))) { throw "找不到本项目根目录：$src" }

if (-not (Test-Path $GroupRepo)) { throw "目标仓库不存在：$GroupRepo" }
$GroupRepo = (Resolve-Path $GroupRepo).Path
if (-not (Test-Path (Join-Path $GroupRepo '.git'))) { throw "不是 git 仓库：$GroupRepo" }

Write-Host '=============================================='
Write-Host "目标仓库 : $GroupRepo"
Write-Host "新分支名 : $NewBranch"
Write-Host "旧分支名 : $OldBranch"
if ($DryRun) { Write-Host '模式     : 仅预演' }
Write-Host '=============================================='

Push-Location $GroupRepo
try
{
    # ---- 1) 拉取远端（失败可容忍：继续用本地已有引用）----
    Write-Host ''
    Write-Host '--- 拉取远端分支 ---'
    $fetched = $false
    for ($i = 1; $i -le 3; $i++)
    {
        git fetch origin --prune 2>$null
        if ($LASTEXITCODE -eq 0) { $fetched = $true; break }
        Write-Host ("  第 {0} 次 fetch 失败，2 秒后重试..." -f $i)
        Start-Sleep -Seconds 2
    }
    if ($fetched)
    {
        Write-Host '远端引用已更新'
    }
    else
    {
        Write-Warning '三次 fetch 均失败（通常是网络问题）。将直接使用本地已有的远端引用继续，结果可能不是最新，但不影响本次操作。'
    }

    # 兜底：确认至少有可用的远端引用
    $remoteRefs = git for-each-ref --format='%(refname)' refs/remotes/origin
    if (-not $remoteRefs)
    {
        throw '本地没有任何 origin/* 引用，无法继续。请先成功执行一次 git fetch 或 git clone。'
    }

    # ---- 2) 确定「目录参考分支」和「代码基准分支」----
    #
    # 两者的区别很重要：
    #   目录参考分支(refBranch)：用来参考「测试文件应该放在哪个目录」，例如队友的 practice/蔡美琳测试
    #   代码基准分支(base)     ：你的新分支实际从哪个分支拉出来，应当是真正的代码分支（codex/...），
    #                            而不是队友的个人分支（那会把她未完成的改动也带进你的分支）
    Write-Host ''
    Write-Host '--- 确定目录参考分支与代码基准分支 ---'

    $refBranch = 'origin/practice/蔡美琳测试'
    $servicePath = $null

    # 先从队友分支取「源码路径」作为目录参考
    git rev-parse --verify --quiet $refBranch | Out-Null
    if ($LASTEXITCODE -eq 0)
    {
        $hit = git ls-tree -r --name-only $refBranch | Select-String -Pattern 'OrderService\.java$' | Select-Object -First 1
        if ($hit) { $servicePath = $hit.Line.Trim(); Write-Host ("  目录参考分支 {0} -> {1}" -f $refBranch, $servicePath) }
        else { Write-Host ("  目录参考分支 {0} 里没有 OrderService.java" -f $refBranch) }
    }
    else
    {
        Write-Host ("  目录参考分支 {0} 不存在" -f $refBranch)
    }

    # 代码基准分支：优先 codex 分支（AI 生成的原始代码），其次 main
    Write-Host ''
    Write-Host '--- 选择代码基准分支 ---'
    $codeCandidates = @('origin/codex/campus-trade-v1', 'origin/main')
    $base = $null
    foreach ($c in $codeCandidates)
    {
        git rev-parse --verify --quiet $c | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Host ("  {0,-36} 不存在，跳过" -f $c); continue }

        # 若已知参考路径，则要求该分支里有同一个文件，确保代码一致
        if ($servicePath)
        {
            $exists = git cat-file -e ("{0}:{1}" -f $c, $servicePath) 2>$null
            if ($LASTEXITCODE -eq 0)
            {
                $base = $c
                Write-Host ("  {0,-36} 包含 {1}  -> 选为基准" -f $c, $servicePath)
                break
            }
            else
            {
                Write-Host ("  {0,-36} 不含 {1}，跳过" -f $c, $servicePath)
            }
        }
        else
        {
            $hit2 = git ls-tree -r --name-only $c | Select-String -Pattern 'OrderService\.java$' | Select-Object -First 1
            if ($hit2)
            {
                $servicePath = $hit2.Line.Trim()
                $base = $c
                Write-Host ("  {0,-36} 命中：{1}" -f $c, $servicePath)
                break
            }
            else { Write-Host ("  {0,-36} 里没有 OrderService.java" -f $c) }
        }
    }

    # 极端兜底：代码分支都没有该文件时，才退而用队友分支当基准
    if (-not $base -and $servicePath)
    {
        Write-Warning '代码分支里都没有该源码文件，退而使用队友分支作为基准（会带入她的提交）。'
        $base = $refBranch
    }

    if (-not $base -or -not $servicePath)
    {
        throw @'
无法确定代码位置：候选分支里都没有 OrderService.java。
请把下面这条命令的输出发给助手：

    cd "<你的 group-repo 路径>"
    git ls-tree -r --name-only origin/main | Select-Object -First 60
'@
    }

    Write-Host ''
    Write-Host "代码基准分支 : $base"
    Write-Host "源码路径参考 : $servicePath"

    # ---- 3) 由源码路径推导测试目录 ----
    # 例：后端/src/main/java/com/campus/trade/service/OrderService.java
    #  ->   后端/src/test/java
    if ($servicePath -notmatch '^(.*?)/src/main/java/(.*)$')
    {
        throw "源码路径不符合 Maven 约定，无法推导测试目录：$servicePath"
    }
    $moduleRoot = $Matches[1]
    $relPath    = $Matches[2]
    $segments   = $relPath -split '/'
    if ($segments.Count -lt 3) { throw "源码路径层级不足：$servicePath" }
    # 去掉最后两段（子包名 + 文件名），得到测试应放的包目录
    $packageDir = ($segments[0..($segments.Count - 3)] -join '/')
    if ($packageDir -notmatch 'campus/trade$')
    {
        throw "推导出的包目录是 $packageDir，与测试文件的 package 不一致，已中止。请把这条信息发给助手：`n  OrderService 路径：$servicePath"
    }
    $testRoot = "$moduleRoot/src/test/java"
    Write-Host ''
    Write-Host "模块根目录 : $moduleRoot"
    Write-Host "测试目录   : $testRoot/$packageDir"

    # 核对测试文件声明是否一致
    $probe = Join-Path $src 'backend\src\test\java\com\campus\trade\OrderLifecycleTests.java'
    if (Test-Path $probe)
    {
        $decl = Select-String -Path $probe -Pattern '^package\s+([\w\.]+);' | Select-Object -First 1
        if ($decl)
        {
            $declPkg = $decl.Matches[0].Groups[1].Value
            if (($declPkg -replace '\.', '/') -ne $packageDir)
            {
                throw "测试声明 package $declPkg，但将放入 $packageDir，不一致，已中止。"
            }
            Write-Host "包名核对   : package $declPkg  OK"
        }
    }

    # 参考队友分支：列出她放在同一测试目录下的文件，确认目录一致
    if ($refBranch)
    {
        git rev-parse --verify --quiet $refBranch | Out-Null
        if ($LASTEXITCODE -eq 0)
        {
            $refTests = git ls-tree -r --name-only $refBranch | Select-String -Pattern "^$([regex]::Escape($testRoot))/$([regex]::Escape($packageDir))/"
            Write-Host ''
            Write-Host "队友分支在 $testRoot/$packageDir 下的文件："
            if ($refTests) { $refTests | ForEach-Object { Write-Host ("  - " + $_.Line.Trim()) } }
            else { Write-Host '  （她这个目录下暂时没有文件）' }
        }
    }

    # ---- 3.5) 检查基准分支里构建/配置文件是否齐全（缺则从本项目补）----
    Write-Host ''
    Write-Host '--- 检查构建与配置文件 ---'
    $fullTree = git ls-tree -r --name-only $base

    # 先看这个模块的 resources 目录下到底有什么配置（避免和 yml 冲突）
    $resPrefix = "$moduleRoot/src/main/resources/"
    $resFiles = $fullTree | Where-Object { $_.StartsWith($resPrefix) }
    Write-Host "  $resPrefix 下现有文件："
    if ($resFiles) { $resFiles | ForEach-Object { Write-Host ("    " + $_) } }
    else { Write-Host '    （空）' }

    $needed = @(
        "$moduleRoot/pom.xml",
        "$moduleRoot/src/main/resources/application.properties",
        "$moduleRoot/src/main/resources/application-demo.properties",
        "$moduleRoot/src/main/resources/application-mysql.properties"
    )
    $missing = @()
    foreach ($n in $needed)
    {
        if ($fullTree -contains $n) { Write-Host ("  {0,-58} 已存在" -f $n) }
        else { Write-Host ("  {0,-58} 缺失" -f $n); $missing += $n }
    }

    # 关键保护：如果基准分支用的是 yml/yaml，就不要补 properties，
    # 否则 properties 优先级更高，会覆盖组里已有的配置（例如 jwt-secret）。
    $hasYaml = $resFiles | Where-Object { $_ -match 'application.*\.ya?ml$' }
    if ($hasYaml -and $missing.Count -gt 0)
    {
        Write-Host ''
        Write-Host '  检测到基准分支使用 YAML 配置，为避免覆盖，将不补入 .properties 文件。'
        $missing = $missing | Where-Object { $_ -notmatch '/resources/application' }
    }

    if ($missing.Count -gt 0)
    {
        Write-Host ''
        Write-Host '  将补入：'
        $missing | ForEach-Object { Write-Host ("    " + $_) }
    }

    # 核对源项目里是否有这些文件可用于补入
    foreach ($n in $missing)
    {
        $localSrc = Join-Path $src ($n -replace '/', '\')
        if (-not (Test-Path $localSrc))
        {
            throw "基准分支缺少 $n ，且本项目里也没有该文件，无法补入。请把这个情况告诉助手。"
        }
    }


    # ---- 4) 判断文档目录用哪个名字 ----
    $tree = git ls-tree --name-only $base
    $docDir = if ($tree -contains '文档') { '文档' } elseif ($tree -contains 'docs') { 'docs' } else { '文档' }
    Write-Host "文档目录   : $docDir"

    if ($DryRun)
    {
        Write-Host ''
        Write-Host '预演结束，未做任何改动。将执行：'
        Write-Host "  1) git switch -C $NewBranch $base"
        Write-Host "  2) 复制 2 个测试到 $testRoot/$packageDir/"
        Write-Host "  3) 复制 2 个文档到 $docDir/"
        Write-Host "  4) 提交并推送 $NewBranch"
        Write-Host "  5) 删除旧分支 $OldBranch（本地与远端）"
        return
    }

    # ---- 5) 建新分支（已存在则重置到基准分支）----
    Write-Host ''
    Write-Host "--- 建立分支 $NewBranch（基于 $base）---"
    git switch -C $NewBranch $base
    if ($LASTEXITCODE -ne 0) { throw '建分支失败。' }

    # 清理旧分支留在工作区里的误建目录（仅当基准分支本身没有该目录时才删）
    if (($tree -notcontains 'backend') -and (Test-Path (Join-Path $GroupRepo 'backend')))
    {
        Write-Host '清理误建的 backend 目录'
        Remove-Item (Join-Path $GroupRepo 'backend') -Recurse -Force
    }

    # ---- 5.5) 补入基准分支缺失的构建/配置文件 ----
    if ($missing.Count -gt 0)
    {
        Write-Host ''
        Write-Host '--- 补入缺失的构建与配置文件 ---'
        foreach ($n in $missing)
        {
            $localSrc = Join-Path $src ($n -replace '/', '\')
            $dst = Join-Path $GroupRepo ($n -replace '/', '\')
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dst) -ErrorAction Stop | Out-Null
            Copy-Item $localSrc $dst -Force -ErrorAction Stop
            if (-not (Test-Path $dst)) { throw "补入失败：$dst" }
            Write-Host ("  {0} 已补入" -f $n)
        }
    }

    # ---- 6) 拷入测试 ----
    Write-Host ''
    Write-Host '--- 拷入测试 ---'
    $testDst = Join-Path $GroupRepo (Join-Path $testRoot $packageDir)
    New-Item -ItemType Directory -Force -Path $testDst -ErrorAction Stop | Out-Null
    foreach ($t in @('OrderLifecycleTests.java', 'OrderDefectReproTests.java'))
    {
        $from = Join-Path $src "backend\src\test\java\com\campus\trade\$t"
        if (-not (Test-Path $from)) { throw "源文件缺失：$from" }
        $to = Join-Path $testDst $t
        Copy-Item $from $to -Force -ErrorAction Stop
        if (-not (Test-Path $to)) { throw "复制失败：$to" }
        Write-Host ("  {0} -> {1}" -f $t, (Join-Path $testRoot $packageDir))
    }

    # ---- 7) 拷入文档 ----
    Write-Host ''
    Write-Host '--- 拷入文档 ---'
    $docDst = Join-Path $GroupRepo $docDir
    New-Item -ItemType Directory -Force -Path $docDst -ErrorAction Stop | Out-Null
    foreach ($d in @('甲-编码质量评价报告.md', '甲-关键代码片段导出.md'))
    {
        $from = Join-Path $src "docs\$d"
        if (-not (Test-Path $from)) { throw "源文件缺失：$from" }
        $to = Join-Path $docDst $d
        Copy-Item $from $to -Force -ErrorAction Stop
        if (-not (Test-Path $to)) { throw "复制失败：$to" }
        Write-Host ("  {0} -> {1}" -f $d, $docDir)
    }

    # ---- 8) 提交 ----
    Write-Host ''
    Write-Host '--- 提交 ---'
    git add -A
    if (-not (git status --porcelain))
    {
        Write-Host '没有需要提交的改动。'
    }
    else
    {
        $msg = @'
陈贝贝：O1/I1 编码质量评价（测试与文档）

- OrderLifecycleTests：17 例，验证现有功能正常
- OrderDefectReproTests：2 例，复现缺陷（预期失败，作为评价证据）
- 文档：编码质量评价报告 + 关键代码片段导出
- 不修改任何业务源码
'@
        $tmp = Join-Path $GroupRepo '.commit-msg.tmp'
        [IO.File]::WriteAllText($tmp, $msg, [Text.UTF8Encoding]::new($false))
        git commit -F $tmp
        Remove-Item $tmp -Force
    }

    Write-Host ''
    Write-Host '--- 本次提交内容 ---'
    git show --stat --oneline HEAD

    # ---- 9) 推送新分支（带重试）----
    Write-Host ''
    Write-Host "--- 推送 $NewBranch ---"
    $pushed = $false
    for ($i = 1; $i -le 3; $i++)
    {
        git push -u origin $NewBranch
        if ($LASTEXITCODE -eq 0) { $pushed = $true; break }
        Write-Host ("  第 {0} 次推送失败，3 秒后重试..." -f $i)
        Start-Sleep -Seconds 3
    }
    if (-not $pushed)
    {
        throw @'
推送三次均失败，通常是网络被重置。本地提交已经做好了，等网络恢复后手动执行：

    cd "<你的 group-repo 路径>"
    git push -u origin <新分支名>

如果一直连不上，可以改用 GitHub 网页上传（Add file -> Upload files）。
'@
    }
    Write-Host '推送成功'

    # ---- 10) 删除旧分支 ----
    Write-Host ''
    Write-Host "--- 删除旧分支 $OldBranch ---"
    git rev-parse --verify --quiet $OldBranch | Out-Null
    if ($LASTEXITCODE -eq 0)
    {
        # 当前不在旧分支上，才能删本地分支
        $cur = (git rev-parse --abbrev-ref HEAD).Trim()
        git branch -D $OldBranch 2>$null
        if ($LASTEXITCODE -ne 0) { Write-Warning "本地删除旧分支失败（当前分支：$cur）" }
    }
    git ls-remote --exit-code --heads origin $OldBranch | Out-Null
    if ($LASTEXITCODE -eq 0)
    {
        git push origin --delete $OldBranch
        if ($LASTEXITCODE -ne 0) { Write-Warning '远端旧分支删除失败，你可以到 GitHub 网页上手动删。' }
    }
    else
    {
        Write-Host '远端没有旧分支，无需删除。'
    }

    # ---- 11) 完成 ----
    Write-Host ''
    Write-Host '=============================================='
    Write-Host '完成。'
    Write-Host "远端分支：$NewBranch"
    Write-Host "查看地址：https://github.com/zmy1692065970-collab/404error/tree/$([uri]::EscapeDataString($NewBranch))"
    Write-Host '=============================================='

    Write-Host ''
    Write-Host '--- 验证：新分支里的测试与文档 ---'
    git ls-tree -r --name-only HEAD | Select-String -Pattern 'OrderLifecycleTests|OrderDefectReproTests|编码质量评价报告|关键代码片段'
}
finally
{
    Pop-Location
}
