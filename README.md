# 拾光校园（首版）

校园二手交易平台的首版可运行工程：Spring Boot REST API、Vue 3 + Vite 前端，以及 H2 演示数据库或 MySQL 持久化数据库。

首版后端使用 Spring Data JPA 完成可运行闭环，同时保留 MyBatis-Plus 3.5.7 依赖，便于下一轮按课程要求迁移 Mapper 实现。

## 环境要求

- Windows 10/11 PowerShell 5.1+（PowerShell 7 也可）
- Java 17+
- Maven 3.9+
- Node.js 20+（含 pnpm 9+）
- MySQL 8+（仅使用 MySQL 模式时需要，且 `mysql.exe` 在 `PATH`）

## 最快启动：H2 演示模式

在项目根目录执行：

```powershell
Set-ExecutionPolicy -Scope Process Bypass
./scripts/start-demo.ps1
```

脚本会在两个 PowerShell 窗口中启动 API 和前端，并在缺少 `frontend\node_modules` 时执行 `pnpm install`。访问：

- 前端：http://localhost:5173
- API：http://localhost:8080
- H2 控制台：http://localhost:8080/h2-console（如后端启用该端点）

演示账号（仅用于本地 H2 演示，密码不得用于生产）：

| 角色 | 学号 | 密码 |
| --- | --- | --- |
| 学生 | `20230001` | `demo123` |
| 管理员 | `90000001` | `admin123` |
| 审核员 | `90000002` | `audit123` |

如启动日志显示后端尚未完成演示数据初始化，可先使用注册页面创建学生账号；管理员和审核员账号由首版演示初始化提供。

## MySQL 模式

先确认 MySQL 服务已启动，并在当前 PowerShell 会话设置连接参数（默认值见下方）：

```powershell
$env:DB_HOST = 'localhost'
$env:DB_PORT = '3306'
$env:DB_NAME = 'campus_trade'
$env:DB_USER = 'root'
$env:DB_PASSWORD = 'change-me'
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\start-mysql.ps1
```

脚本依次执行 `database\init_schema.sql` 和 `database\demo_migration.sql`，再以 `mysql` profile 启动 API，并启动 Vite 前端。也可直接传参：

```powershell
.\scripts\start-mysql.ps1 -DbHost localhost -DbPort 3306 -DbName campus_trade -DbUser root -DbPassword 'change-me'
```

MySQL 模式不会自动写入演示账号；需要通过注册接口或项目自己的数据导入流程创建账号。数据库迁移为幂等的，可重复执行。

## 分开启动 API 与前端

```powershell
cd backend
mvn package '-DskipTests'
java -jar target/campus-trade-0.1.0.jar --spring.profiles.active=demo
```

另开一个 PowerShell：

```powershell
cd frontend
pnpm install
$env:VITE_API_BASE = 'http://localhost:8080/api'
pnpm dev
```

生产构建检查：

```powershell
cd frontend
pnpm build
```

## 当前范围与限制

- 学校统一身份认证是教学模拟，不连接真实校方系统。
- 不包含在线支付、真实物流或对象存储；图片地址使用前端/演示数据。
- 首版覆盖商品浏览、发布审核、收藏、咨询、下单和基础管理流程；复杂退货争议、自动定时处置、统计导出等留待后续迭代。
- `database\init_schema.sql` 是原始设计表结构；`demo_migration.sql` 仅补充应用首版所需的密码哈希和角色字段。
- 默认 JWT 密钥和演示密码仅适合本地开发，部署前必须替换并使用安全密钥管理。






