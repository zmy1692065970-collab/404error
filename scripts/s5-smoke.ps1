# S5 端到端冒烟：用真实 HTTP 接口把「注册 → 发布 →  submit → 审核 → 下单 → 通知 → 交付 → 收货」跑一遍，
# 并校验站内信、未读数、标记已读、辅助任务（扫描/补发）与健康探针。
#
# 用法：
#   .\scripts\s5-smoke.ps1                                  # 后端已在 http://localhost:8080
#   .\scripts\s5-smoke.ps1 -BaseUrl http://localhost:8080
#
# 说明：
#   - 断言只用 ASCII 字段（状态枚举、模板编码、计数），避免 PowerShell 5.1 下载入 JSON 中文编码问题；
#   - 每步输出 [PASS]/[FAIL]，最后按失败数返回退出码（0=全通过），原始输出写入 evidence/s5/。
[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://localhost:8080',
    [string]$EvidenceDir,
    [string]$AdminStudentId = '90000001',
    [string]$AdminPassword = 'admin123'
)

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $EvidenceDir)
{
    $EvidenceDir = Join-Path (Join-Path $repoRoot 'evidence') 's5\smoke'
}
New-Item -ItemType Directory -Force -Path $EvidenceDir | Out-Null

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$logFile = Join-Path $EvidenceDir "smoke-$stamp.log"
$resultFile = Join-Path $EvidenceDir "smoke-$stamp.json"

$script:steps = @()
$script:failures = 0

function Write-Log
{
    param([string]$Text)
    $line = "$(Get-Date -Format 'HH:mm:ss') $Text"
    Write-Host $line
    Add-Content -LiteralPath $logFile -Value $line -Encoding UTF8
}

# 记录一步结果
function Add-Step
{
    param([string]$Name, [bool]$Ok, [string]$Detail)
    $script:steps += [pscustomobject]@{ name = $Name; ok = $Ok; detail = $Detail }
    if ($Ok)
    {
        Write-Log "[PASS] $Name $Detail"
    }
    else
    {
        $script:failures++
        Write-Log "[FAIL] $Name $Detail"
    }
}

# 统一调用后端接口：返回解析后的 data 字段（失败抛异常，由调用方 catch）
function Invoke-Api
{
    param(
        [string]$Method,
        [string]$Path,
        [object]$Body,
        [string]$Token,
        [string]$IdempotencyKey,
        [switch]$Raw
    )
    $headers = @{}
    if ($Token)
    {
        $headers['Authorization'] = "Bearer $Token"
    }
    if ($IdempotencyKey)
    {
        $headers['Idempotency-Key'] = $IdempotencyKey
    }
    $request = @{
        Method          = $Method
        Uri             = "$BaseUrl$Path"
        TimeoutSec      = 30
        # PS5.1 在部分环境（含 IE 引擎初始化失败）下必须显式使用基础解析，
        # 否则 Invoke-WebRequest 会抛 NullReferenceException，这里统一加上（PS7 中该参数为空操作）。
        UseBasicParsing = $true
    }
    if ($headers.Count -gt 0)
    {
        $request['Headers'] = $headers
    }
    if ($null -ne $Body)
    {
        # 必须显式按 UTF-8 发字节：PS5.1 直接把字符串当 Body 时会按默认编码发送，中文会变成 '???'，
        # 这是本分支实测踩到的问题（见 docs/S5-验收记录.md）。
        $json = $Body | ConvertTo-Json -Depth 8 -Compress
        $request['ContentType'] = 'application/json; charset=utf-8'
        $request['Body'] = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    $response = Invoke-WebRequest @request
    # 响应体同样按 UTF-8 解码（PS5.1 在没有 charset 时按 ISO-8859-1 处理，中文会变乱码）
    $json = (ConvertFrom-Utf8Response -Response $response) | ConvertFrom-Json
    if ($Raw)
    {
        return $json
    }
    if ($null -ne $json -and $null -ne $json.PSObject.Properties['code'])
    {
        if ($json.code -ne 0)
        {
            throw "业务错误 code=$($json.code) message=$($json.message)"
        }
        return $json.data
    }
    return $json
}

# PS5.1 在缺少 charset 的响应上按 ISO-8859-1 解码，这里统一按 UTF-8 取回文本
function ConvertFrom-Utf8Response
{
    param([Parameter(Mandatory = $true)]$Response)
    try
    {
        if ($null -ne $Response.RawContentStream)
        {
            $bytes = $Response.RawContentStream.ToArray()
            if ($bytes.Length -gt 0)
            {
                return [System.Text.Encoding]::UTF8.GetString($bytes)
            }
        }
    }
    catch
    {
        Write-Log "[WARN] utf8 decode fallback: $($_.Exception.Message)"
    }
    return [string]$Response.Content
}

function Wait-Health
{
    param([int]$TimeoutSeconds = 90)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline)
    {
        try
        {
            $live = Invoke-RestMethod -Method Get -Uri "$BaseUrl/api/health/live" -TimeoutSec 5
            if ($live.status -eq 'UP')
            {
                return $true
            }
        }
        catch
        {
            Start-Sleep -Milliseconds 500
        }
    }
    return $false
}

# 生成一张真实可解码的 PNG（后端会校验图片内容，手写 base64 假图会被拒绝）
function New-SmokePng
{
    Add-Type -AssemblyName System.Drawing
    $bitmap = New-Object System.Drawing.Bitmap 40, 40
    $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
    $graphics.Clear([System.Drawing.Color]::FromArgb(255, 68, 114, 196))
    $graphics.Dispose()
    $stream = New-Object System.IO.MemoryStream
    $bitmap.Save($stream, [System.Drawing.Imaging.ImageFormat]::Png)
    $bitmap.Dispose()
    return $stream.ToArray()
}

# 上传 multipart 文件：PS5.1 的 Invoke-WebRequest 没有 -Form，改用 .NET HttpClient
function Invoke-Upload
{
    param(
        [string]$Path,
        [byte[]]$Bytes,
        [string]$FileName,
        [string]$Token
    )
    Add-Type -AssemblyName System.Net.Http
    $client = New-Object System.Net.Http.HttpClient
    $client.DefaultRequestHeaders.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue('Bearer', $Token)
    $form = New-Object System.Net.Http.MultipartFormDataContent
    $file = New-Object System.Net.Http.ByteArrayContent(@(, $Bytes))
    $file.Headers.ContentType = New-Object System.Net.Http.Headers.MediaTypeHeaderValue('image/png')
    $form.Add($file, 'file', $FileName)
    $response = $client.PostAsync("$BaseUrl$Path", $form).Result
    $text = $response.Content.ReadAsStringAsync().Result
    $client.Dispose()
    if (-not $response.IsSuccessStatusCode)
    {
        throw "upload failed $([int]$response.StatusCode): $text"
    }
    return ($text | ConvertFrom-Json).data
}

Write-Log "Smoke test against $BaseUrl"

# ---------- 0. 健康探针（免登录） ----------
try
{
    $ready = Invoke-RestMethod -Method Get -Uri "$BaseUrl/api/health/ready" -TimeoutSec 10
    Add-Step 'health.ready' ($ready.status -eq 'UP' -and $ready.checks.database -eq 'UP') "status=$($ready.status) database=$($ready.checks.database)"
}
catch
{
    Add-Step 'health.ready' $false $_.Exception.Message
}
try
{
    $info = Invoke-RestMethod -Method Get -Uri "$BaseUrl/api/health/info" -TimeoutSec 10
    Add-Step 'health.info' ($info.notification.channel -eq 'IN_APP') "channel=$($info.notification.channel) backoff=$($info.notification.backoffMinutes)"
}
catch
{
    Add-Step 'health.info' $false $_.Exception.Message
}

# ---------- 1. 账号 ----------
$suffix = (Get-Date -Format 'HHmmss')
# S1 学生认证在 demo（simulated identity）模式下只承认一个固定 fixture：
#   SimulatedIdentityAdapter.FIXTURE = 20260001 / 陈同学 / 计算机学院，模拟票据 S1-DEMO-20260001。
# 因此任意新注册学号都无法通过认证（会得到 AUTH_FAIL「票据或在校身份材料不匹配」），
# 而发布商品 / 下单要求 VERIFIED（TRADE_CREATE），这里直接使用 DemoDataConfig 播种的已认证账号。
$sellerId = '20230001'
$buyerId = '20230002'
$password = 'demo123'

function Login-Demo
{
    param([string]$StudentId)
    return (Invoke-Api -Method Post -Path '/api/auth/login' -Body @{ studentId = $StudentId; password = $password })
}

try
{
    $seller = Login-Demo -StudentId $sellerId
    Add-Step 'auth.login.seller' (-not [string]::IsNullOrWhiteSpace($seller.token)) "userId=$($seller.user.id)"
}
catch
{
    Add-Step 'auth.login.seller' $false $_.Exception.Message
    throw
}
try
{
    $buyer = Login-Demo -StudentId $buyerId
    Add-Step 'auth.login.buyer' (-not [string]::IsNullOrWhiteSpace($buyer.token)) "userId=$($buyer.user.id)"
}
catch
{
    Add-Step 'auth.login.buyer' $false $_.Exception.Message
    throw
}

# 管理员（demo profile 由 DemoDataConfig 播种）
$adminToken = $null
try
{
    $admin = Invoke-Api -Method Post -Path '/api/auth/login' -Body @{ studentId = $AdminStudentId; password = $AdminPassword }
    $adminToken = $admin.token
    Add-Step 'auth.login.admin' (-not [string]::IsNullOrWhiteSpace($adminToken)) "admin=$($admin.user.studentId)"
}
catch
{
    Add-Step 'auth.login.admin' $false $_.Exception.Message
}

# ---------- 2. 发布 → 提交审核 → 审核通过 ----------
$itemTitle = "S5烟测教材$suffix"
try
{
    $item = Invoke-Api -Method Post -Path '/api/items' -Token $seller.token -Body @{
        categoryId     = 'cat-textbook'
        title          = $itemTitle
        description    = 'S5 端到端冒烟用商品'
        price          = 26.50
        itemCondition  = 'LIKE_NEW'
        deliveryMethod = 'IN_PERSON'
    }
    Add-Step 'item.create' ($item.status -eq 'DRAFT') "status=$($item.status)"
    # 中文标题必须原样往返（验证请求体按 UTF-8 发送、后端按 UTF-8 存取）
    Add-Step 'item.create.title-roundtrip' ($item.title -eq $itemTitle) "title=$($item.title)"
}
catch
{
    Add-Step 'item.create' $false $_.Exception.Message
    throw
}
$itemId = $item.id
try
{
    # 提交审核要求 1～9 张图片，先上传一张真实 PNG
    $png = New-SmokePng
    $image = Invoke-Upload -Path "/api/items/$itemId/images" -Bytes $png -FileName "smoke-$suffix.png" -Token $seller.token
    Add-Step 'item.image.upload' (-not [string]::IsNullOrWhiteSpace($image.id)) "imageId=$($image.id)"
    $submitted = Invoke-Api -Method Post -Path "/api/items/$itemId/submit" -Token $seller.token
    Add-Step 'item.submit' ($submitted.status -eq 'PENDING_REVIEW') "status=$($submitted.status)"
}
catch
{
    Add-Step 'item.submit' $false $_.Exception.Message
}

if ($adminToken)
{
    try
    {
        $auditor = Invoke-Api -Method Post -Path '/api/auth/login' -Body @{ studentId = '90000002'; password = 'audit123' }
        # 审核流要求先领取再审核（S5 合并后 ItemService.audit 校验 claimedBy）
        Invoke-Api -Method Put -Path "/api/review-queue/$itemId/claim" -Token $auditor.token | Out-Null
        Invoke-Api -Method Put -Path "/api/review-queue/$itemId/approve" -Token $auditor.token | Out-Null
        $listed = Invoke-Api -Method Get -Path "/api/items/$itemId"
        Add-Step 'item.audit.approve' ($listed.status -eq 'LISTED') "status=$($listed.status)"
    }
    catch
    {
        Add-Step 'item.audit.approve' $false $_.Exception.Message
    }
}
else
{
    Add-Step 'item.audit.approve' $false 'no admin token (audit requires auditor account)'
}

# ---------- 3. 下单 ----------
try
{
    # 下单接口要求幂等键（S5 合并后新增），必须显式提供
    $idempotencyKey = [guid]::NewGuid().ToString()
    $order = Invoke-Api -Method Post -Path '/api/orders' -Token $buyer.token -IdempotencyKey $idempotencyKey -Body @{
        itemId             = $itemId
        agreedDeliveryTime = (Get-Date).AddDays(1).ToString('yyyy-MM-ddTHH:mm:ss')
        agreedDeliveryPlace = '图书馆一楼'
    }
    Add-Step 'order.create' ($order.status -eq 'PENDING_SELLER_CONFIRM') "orderId=$($order.id) status=$($order.status)"
}
catch
{
    Add-Step 'order.create' $false $_.Exception.Message
    throw
}
$orderId = $order.id

# ---------- 4. 通知链路：扫描补偿 + 立即补发（有管理员时强制跑，无则等待定时任务） ----------
# 通知是异步投递（ADR-07），所以这里“触发一次补发 + 轮询到最终送达”，
# 不假设某个瞬时状态（与单元测试里的 deliverAll 同一思路）。
function Invoke-NotifyPipeline
{
    if ($adminToken)
    {
        try
        {
            Invoke-Api -Method Post -Path '/api/admin/notifications/scan' -Token $adminToken | Out-Null
            Invoke-Api -Method Post -Path '/api/admin/notifications/relay' -Token $adminToken | Out-Null
        }
        catch
        {
            Write-Log "[WARN] admin pipeline failed: $($_.Exception.Message)"
        }
    }
}

# 轮询某人的通知，直到出现指定模板 + 业务对象，或超时
function Wait-Notification
{
    param(
        [string]$Token,
        [string]$TemplateCode,
        [string]$RefId,
        [int]$TimeoutSeconds = 15
    )
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $last = 0
    while ((Get-Date) -lt $deadline)
    {
        Invoke-NotifyPipeline
        try
        {
            $inbox = Invoke-Api -Method Get -Path '/api/notifications?page=1&pageSize=50' -Token $Token
            $matches = @($inbox.items | Where-Object { $_.refId -eq $RefId -and $_.templateCode -eq $TemplateCode })
            $last = $matches.Count
            if ($last -ge 1)
            {
                return $matches
            }
        }
        catch
        {
            Write-Log "[WARN] poll notifications failed: $($_.Exception.Message)"
        }
        Start-Sleep -Milliseconds 800
    }
    return @()
}

try
{
    $orderNotices = @(Wait-Notification -Token $seller.token -TemplateCode 'ORDER_CREATED' -RefId $orderId)
    Add-Step 'notify.seller.order_created' ($orderNotices.Count -eq 1) "count=$($orderNotices.Count)"
}
catch
{
    Add-Step 'notify.seller.order_created' $false $_.Exception.Message
}

try
{
    $unread = Invoke-Api -Method Get -Path '/api/notifications/unread-count' -Token $seller.token
    Add-Step 'notify.unread_count' ($unread.unread -ge 1) "unread=$($unread.unread)"
}
catch
{
    Add-Step 'notify.unread_count' $false $_.Exception.Message
}

try
{
    $markAll = Invoke-Api -Method Put -Path '/api/notifications/read-all' -Token $seller.token
    Add-Step 'notify.mark_all_read' ($markAll.unread -eq 0) "updated=$($markAll.updated) unread=$($markAll.unread)"
}
catch
{
    Add-Step 'notify.mark_all_read' $false $_.Exception.Message
}

# ---------- 5. 卖家确认 → 登记交付 → 买家确认收货 ----------
try
{
    # POST 必须带 JSON 体：PS5.1 无 Body 时会发 application/x-www-form-urlencoded，被 Spring 判 415/401
    $accepted = Invoke-Api -Method Post -Path "/api/orders/$orderId/seller-confirm" -Token $seller.token -Body @{}
    Add-Step 'order.seller_confirm' ($accepted.status -eq 'PENDING_HANDOVER') "status=$($accepted.status)"
}
catch
{
    Add-Step 'order.seller_confirm' $false $_.Exception.Message
}
Invoke-NotifyPipeline
try
{
    $acceptedNotices = @(Wait-Notification -Token $buyer.token -TemplateCode 'ORDER_ACCEPTED' -RefId $orderId)
    Add-Step 'notify.buyer.order_accepted' ($acceptedNotices.Count -eq 1) "count=$($acceptedNotices.Count)"
}
catch
{
    Add-Step 'notify.buyer.order_accepted' $false $_.Exception.Message
}

try
{
    # 登记交付要求 1～3 张交付凭证，先上传一张
    $pngHandover = New-SmokePng
    $handoverImage = Invoke-Upload -Path "/api/orders/$orderId/evidence" -Bytes $pngHandover -FileName "handover-$suffix.png" -Token $seller.token
    Invoke-Api -Method Post -Path "/api/orders/$orderId/handover" -Token $seller.token -Body @{
        actualDeliveryTime = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ss')
        deliveryPlace      = '图书馆一楼'
        deliveryMethod     = 'IN_PERSON'
        evidenceIds        = @($handoverImage.id)
    } | Out-Null
    $handoverNotices = @(Wait-Notification -Token $buyer.token -TemplateCode 'ORDER_HANDOVER_RECORDED' -RefId $orderId)
    Add-Step 'order.handover' ($handoverNotices.Count -eq 1) "count=$($handoverNotices.Count)"
}
catch
{
    Add-Step 'order.handover' $false $_.Exception.Message
}

try
{
    $completed = Invoke-Api -Method Post -Path "/api/orders/$orderId/complete" -Token $buyer.token -IdempotencyKey ([guid]::NewGuid().ToString()) -Body @{}
    Add-Step 'order.complete' ($completed.status -eq 'COMPLETED') "status=$($completed.status)"
}
catch
{
    Add-Step 'order.complete' $false $_.Exception.Message
}
try
{
    $sellerDone = @(Wait-Notification -Token $seller.token -TemplateCode 'ORDER_COMPLETED' -RefId $orderId).Count
    $buyerDone = @(Wait-Notification -Token $buyer.token -TemplateCode 'ORDER_COMPLETED' -RefId $orderId).Count
    Add-Step 'notify.both.order_completed' ($sellerDone -eq 1 -and $buyerDone -eq 1) "seller=$sellerDone buyer=$buyerDone"
}
catch
{
    Add-Step 'notify.both.order_completed' $false $_.Exception.Message
}

# ---------- 6. 管理端：队列统计、任务留痕、故障注入 + 手动补发 ----------
if ($adminToken)
{
    try
    {
        $stats = Invoke-Api -Method Get -Path '/api/admin/notifications/stats' -Token $adminToken
        Add-Step 'admin.stats' ($null -ne $stats) "pending=$($stats.pending) retrying=$($stats.retrying) dead=$($stats.dead) delivered=$($stats.delivered)"
    }
    catch
    {
        Add-Step 'admin.stats' $false $_.Exception.Message
    }
    try
    {
        $tasks = Invoke-Api -Method Get -Path '/api/admin/notifications/tasks' -Token $adminToken
        $hasRelay = @($tasks | Where-Object { $_.taskName -eq 'OUTBOX_RELAY' }).Count -ge 1
        $hasScan = @($tasks | Where-Object { $_.taskName -eq 'STATE_CHANGE_SCAN' }).Count -ge 1
        Add-Step 'admin.task_logs' ($hasRelay -and $hasScan) "rows=$(@($tasks).Count) relay=$hasRelay scan=$hasScan"
    }
    catch
    {
        Add-Step 'admin.task_logs' $false $_.Exception.Message
    }
    try
    {
        # 注入 1 次通道故障 → 本条事件应进入待补发，再由管理员手动补发成功
        $selfTest = Invoke-Api -Method Post -Path '/api/admin/notifications/self-test?failTimes=1' -Token $adminToken
        $eventId = $selfTest.event.id
        $injectOk = ($selfTest.event.status -eq 'RETRYING' -and $selfTest.event.attempts -ge 1)
        Add-Step 'admin.fault_inject' $injectOk "status=$($selfTest.event.status) attempts=$($selfTest.event.attempts)"
        $retried = Invoke-Api -Method Post -Path "/api/admin/notifications/outbox/$eventId/retry" -Token $adminToken
        Add-Step 'admin.manual_retry' ($retried.status -eq 'DELIVERED') "status=$($retried.status)"
    }
    catch
    {
        Add-Step 'admin.fault_inject' $false $_.Exception.Message
    }
    try
    {
        $inbox = Invoke-Api -Method Get -Path '/api/notifications?page=1&pageSize=50' -Token $adminToken
        $selfNotices = @($inbox.items | Where-Object { $_.templateCode -eq 'SELF_TEST' })
        Add-Step 'notify.self_test_readable' ($selfNotices.Count -ge 1) "count=$($selfNotices.Count)"
    }
    catch
    {
        Add-Step 'notify.self_test_readable' $false $_.Exception.Message
    }
}

# ---------- 汇总 ----------
$total = $script:steps.Count
$passed = $total - $script:failures
$summary = [pscustomobject]@{
    timestamp = (Get-Date).ToString('s')
    baseUrl   = $BaseUrl
    total     = $total
    passed    = $passed
    failed    = $script:failures
    steps     = $script:steps
}
$summary | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $resultFile -Encoding UTF8

Write-Log "==================== SUMMARY: passed=$passed failed=$($script:failures) total=$total ===================="
Write-Log "log: $logFile"
Write-Log "json: $resultFile"

if ($script:failures -gt 0)
{
    exit 1
}
exit 0
