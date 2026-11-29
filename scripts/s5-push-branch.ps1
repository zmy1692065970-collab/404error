# S5 分支提交并推送到 GitHub（在你本地检查、运行通过之后执行）：
#   1) 校验当前仓库/分支（默认 feature/s5-notification-deploy，不会动 master 与组员分支）；
#   2) 打印将提交的文件清单，便于人工复核“没有碰组员的代码”；
#   3) git add + commit（提交信息含 S5 交付清单）；
#   4) 配置 origin（可选）并 push 该分支。
#
# 用法：
#   .\scripts\s5-push-branch.ps1 -DryRun                                   # 只看会提交什么
#   .\scripts\s5-push-branch.ps1                                          # 提交 + 推送
#   .\scripts\s5-push-branch.ps1 -RepoUrl https://github.com/xxx/yyy.git  # 指定仓库
#
# 安全说明：不 force push、不改 master、不删除任何分支；推送前会再次确认当前分支名。
[CmdletBinding()]
param(
    [string]$RepoUrl = 'https://github.com/zmy1692065970-collab/404error.git',
    [string]$Branch = 'feature/s5-notification-deploy',
    [string]$Remote = 'origin',
    [string]$MessageFile,
    [switch]$DryRun,
    [switch]$SkipPush
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
try
{
    if (-not (Test-Path -LiteralPath (Join-Path $repoRoot '.git')))
    {
        throw "not a git repository: $repoRoot"
    }

    $current = (git rev-parse --abbrev-ref HEAD).Trim()
    Write-Host "current branch: $current"
    if ($current -eq 'HEAD')
    {
        throw 'detached HEAD, refuse to commit'
    }
    if ($current -ne $Branch)
    {
        throw "current branch is '$current', expected '$Branch'. Switch first: git switch $Branch"
    }

    Write-Host ''
    Write-Host '=== changes to commit ==='
    git status --porcelain
    git diff --stat
    if (-not (git status --porcelain))
    {
        throw 'nothing to commit (working tree clean)'
    }

    if ($DryRun)
    {
        Write-Host ''
        Write-Host 'DryRun：以上为将要提交/推送的内容，未做任何改动。'
        exit 0
    }

    git add -A
    if (-not $MessageFile)
    {
        $MessageFile = Join-Path $env:TEMP 's5-commit-msg.txt'
    }
    $message = @'
feat(s5): 通知与部署验收（站内信 outbox 补发、定时任务保护、健康探针、备份恢复）

S5 范围（架构 §18.1）：通知全链路 + 定时任务 + 部署验收。

新增（不影响组员正在修改的代码）：
- backend/src/main/java/com/campus/trade/notify/**：站内信/事件发件箱/退避补发/任务保护/健康探针
- backend/src/test/java/com/campus/trade/notify/**：S5 的 26 个用例（通知链路、补发、任务幂等、健康、可追踪性）
- frontend/src/views/NotificationCenter.vue、frontend/src/api/notifications.js：通知中心页面
- frontend/package.json、frontend/pnpm-workspace.yaml：补齐前端可构建的最小工程描述
- scripts/s5-smoke.ps1、s5-clean-deploy.ps1、s5-backup-db.ps1、s5-restore-db.ps1：端到端验收与备份恢复
- database/s5_notification_schema.sql：三张新表 DDL（PostgreSQL/MySQL）
- docs/S5-通知与部署实现说明.md、docs/S5-需求覆盖矩阵.md、docs/S5-验收记录.md
- evidence/s5/**：真实运行的原始输出

对既有文件的三处最小接线：
- backend/pom.xml：新增 spring-boot-starter-aop 依赖
- backend/src/main/java/com/campus/trade/security/SecurityConfig.java：放行 /api/health/**
- frontend/src/App.vue：新增通知中心入口与页面分支（4 行）

验证：cd backend; mvn -o test -> 55 个用例全绿；scripts/s5-clean-deploy.ps1 全流程通过。
'@
    [System.IO.File]::WriteAllText($MessageFile, $message, (New-Object System.Text.UTF8Encoding($false)))
    git commit -F $MessageFile
    if ($LASTEXITCODE -ne 0)
    {
        throw "git commit failed with exit code $LASTEXITCODE"
    }
    Write-Host ''
    Write-Host '=== commit created ==='
    git show --stat --oneline HEAD

    if ($SkipPush)
    {
        Write-Host 'SkipPush：已提交，未推送。'
        exit 0
    }

    $existing = git remote
    if ($existing -contains $Remote)
    {
        Write-Host "remotes: $Remote already exists, keep it"
        git remote -v
    }
    else
    {
        Write-Host "remotes: adding $Remote -> $RepoUrl"
        git remote add $Remote $RepoUrl
    }

    Write-Host ''
    Write-Host "=== push $Branch ==="
    Write-Host '推送时如需 GitHub 登录，请按提示在浏览器完成。'
    git push -u $Remote $Branch
    if ($LASTEXITCODE -ne 0)
    {
        throw "git push failed with exit code $LASTEXITCODE"
    }

    Write-Host ''
    Write-Host '=== done ==='
    Write-Host ("查看地址: " + ($RepoUrl -replace '\.git$', '') + "/tree/$Branch")
    Write-Host '提醒：master 与组员分支均未改动；如需评审后合并，请在 GitHub 上发起 PR。'
}
finally
{
    Pop-Location
}
