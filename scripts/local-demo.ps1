[CmdletBinding()]
param([int]$ApiPort = 8081)

# 本机演示后端：不装 PostgreSQL / MinIO 也能把页面跑起来（H2 文件库 + PostgreSQL 兼容模式）。
#
# 用法（在项目根目录）：
#   ./scripts/local-demo.ps1                 # 默认 8081
#   ./scripts/local-demo.ps1 -ApiPort 18081  # 换端口（前端需对应设置 VITE_API_BASE）
#
# 前置：JDK 17 + Maven 3.9+，首次运行需要联网下载一次依赖。
# 数据：H2 文件库，数据保存在 backend/data/local；首次启动时初始化演示账号和商品。

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$backendRoot = Join-Path $repoRoot 'backend'
Push-Location $backendRoot
try {
    # 1. 编译并复制资源：application-local.yml 与 db/migration 都要落进 target/classes
    mvn.cmd -q -DskipTests clean test-compile
    if ($LASTEXITCODE -ne 0) { throw '后端编译失败' }

    # 2. 生成含 test 作用域的类路径：H2 驱动和 db/migration/h2 目录都在 test 作用域里
    if (!(Test-Path 'target\cp.txt')) {
        mvn.cmd -q dependency:build-classpath '-Dmdep.includeScope=test' '-Dmdep.outputFile=target\cp.txt'
        if ($LASTEXITCODE -ne 0) { throw '生成依赖类路径失败' }
    }

    # 3. 直接启动 JVM。中文路径下 mvn spring-boot:run 解析不到主类，所以这里不用它。
    $deps = (Get-Content 'target\cp.txt' -Raw).Trim()
    $classpath = "target\classes;target\test-classes;$deps"
    Write-Host "API: http://127.0.0.1:$ApiPort/api （H2 文件库，Ctrl+C 结束）"
    Write-Host "演示账号：卖家 20230001/demo123、买家 20230002/demo123、管理员 90000001/admin123、审核员 90000002/audit123"
    java -cp $classpath com.campus.trade.CampusTradeApplication `
        '--spring.profiles.active=demo,local' `
        "--server.port=$ApiPort" `
        '--server.address=127.0.0.1'
} finally {
    Pop-Location
}
