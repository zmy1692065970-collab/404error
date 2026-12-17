# 拾光校园 · 校园二手交易平台

Vue 3 前端通过 Spring Boot REST API 操作商品、身份认证与审核。运行时使用 PostgreSQL 保存业务记录、Flyway 升级表结构、MinIO 保存私有图片。应用在启动时用 Hibernate 校验实体和表是否匹配。

## 仓库结构与协作

`main` 是唯一集成主线，需求文档与 S1–S5 代码都在这条线上。目录说明、分支命名、提交流程与本地验证命令见 [docs/collaboration.md](docs/collaboration.md)；团队总纲见 [docs/team-charter.md](docs/team-charter.md)。

本分支的接口约定见[软件架构设计方案（讨论稿）](docs/软件架构设计方案_讨论稿（3）.md)。

## 本机 Windows 演示

需要 Java 17、Maven、Node.js 20+ 和 pnpm 9+。本机已在 `%LOCALAPPDATA%/campus-trade-tools` 安装 PostgreSQL 16 和 MinIO。换机时把包含 bin、lib、share 的 Windows PostgreSQL 16 目录放在该目录下的 `pg16`，把 MinIO 服务端放在 `minio/minio.exe`。

从项目根目录在 PowerShell 运行

~~~powershell
./scripts/start-demo.ps1
~~~

浏览器打开 `http://localhost:5173`，API 位于 `http://localhost:8081/api`。脚本检查端口、启动本地依赖、构建后端并启动 Vite。若端口已有服务，可使用 `-ApiPort 18081 -FrontendPort 15173`。按 Ctrl+C 结束本次前后端。PostgreSQL 与 MinIO 继续保存数据。

首次运行会在 `%LOCALAPPDATA%/campus-trade-demo` 创建数据目录和独立随机凭据。PostgreSQL 监听 127.0.0.1:55433，MinIO API 和控制台分别使用 19000、19001，均绑定回环地址。备份时应同时保管数据库、对象目录和 `settings.json` 中的密钥。商品图片的私有桶在首次上传时创建。

本地演示服务启动后，可从项目根目录运行 `node scripts/import-demo-items.mjs`，将旧版首页的 6 件示例商品连同示意图导入。脚本通过卖家和审核员接口上架商品，图片保存在 MinIO。首次导入需要联网获取示意图，重复运行会保留同名的已上架商品。使用其他后端端口时，在命令末尾加上端口号。

本地「校园求购」的样例可用 `node scripts/import-wanted-demo.mjs` 导入。小林和小周分别发布求购，两人的「我的求购」各有一条已结束的记录。如果已导入对应在售商品，脚本也会用两个演示账号沟通，并在私聊中发送预算内的商品。买家查看详情并确认预约后，进入普通订单流程。重复运行会复用已有记录。

### 导入工作台演示数据

启动 demo 后，在项目根目录运行以下命令。默认后端端口为 8081，其他端口作为最后一个参数传入。图片和模拟证据随仓库提供，使用下表中的演示账号。

~~~powershell
node scripts/import-workbench-demo.mjs
~~~

审核员在「商品审核」能看到待领取的线性代数习题册和已领取的双肩运动包，在「举报队列」能看到阅读灯的待受理举报和词汇手册的核实中举报。商品统一带有「【工作台测试】」前缀。重复运行会复用同名同描述的商品和已有举报，保留已完成的审核或处置结果。

### 验证集市和订单

- 集市每页显示 10 件。搜索、分类、价格区间、成色、交付方式和排序写入网址；更改筛选后回到第一页。进入详情后可以刷新，浏览器返回可恢复筛选与页码。
- 在「我的订单」切换「我买到的」和「我卖出的」，各栏可按待卖家确认、待交付、已完成、已取消、退货中和纠纷中筛选，数量单独统计。两个认证学生分别发布商品并互相预约后，可以用同一账号核对两栏的交易。
- 分页请求示例为 GET /api/items?page=2&pageSize=10&sort=priceAsc，返回 items、total、page、pageSize。页码从 1 开始，每页最多 100 件。省略两个分页参数时保留原有数组格式。

| 演示身份 | 学号 | 密码 |
| --- | --- | --- |
| 卖家 | 20230001 | demo123 |
| 买家 | 20230002 | demo123 |
| 审核员 | 90000002 | audit123 |
| 管理员 | 90000001 | admin123 |
| 复核管理员（第二位管理员，用于验证改判） | 90000003 | admin123 |

只有 demo 环境的空账号库会写入这些账号。已有数据库沿用原来的密码、商品和审核记录。演示认证票据为 `S1-DEMO-20260001`，对应学号 20260001、姓名陈同学、计算机学院。

## IntelliJ IDEA 与分开启动

将 `backend/pom.xml` 导入为 Maven 工程，使用 JDK 17。先在项目根目录运行 `. ./scripts/start-services.ps1`。脚本会创建供 IDE 读取的本地环境文件 `%LOCALAPPDATA%/campus-trade-demo/idea.env`。在 Application 运行配置选 `com.campus.trade.CampusTradeApplication`、backend 模块、上述环境文件，并设置程序参数 `--spring.profiles.active=demo --server.port=8081`。

在独立终端启动前端

~~~powershell
cd frontend
pnpm install --frozen-lockfile
pnpm dev
~~~

构建前端时如果报 `[vite:esbuild-transpile] remove ...\Temp\esbuild-...: Access is denied.`，说明安全软件锁住了系统临时目录。把临时目录指向项目内的 `.tmp`（已被 `.gitignore` 忽略）再构建即可：

~~~powershell
New-Item -ItemType Directory -Force .tmp | Out-Null
$env:TMPDIR = "$PWD\.tmp"; $env:TEMP = "$PWD\.tmp"; $env:TMP = "$PWD\.tmp"
pnpm build
~~~

也可在项目根目录从同一 PowerShell 终端运行后端

~~~powershell
. ./scripts/start-services.ps1
cd backend
mvn spring-boot:run '-Dspring-boot.run.profiles=demo'
~~~

## Docker Compose

容器部署含应用、PostgreSQL 和 MinIO。应用镜像打包 Vue 静态页面。将以下变量配置在部署主机环境或项目根目录的本地 `.env` 文件中。数据库口令、JWT 密钥与 MinIO 私钥每项至少 32 个字符。身份加密密钥是 32 个随机字节的 Base64 编码，各密钥独立生成并持久保存。

| 环境变量 | 用途 |
| --- | --- |
| DB_PASSWORD | PostgreSQL 密码 |
| APP_JWT_SECRET | 登录令牌签名 |
| CAMPUS_IDENTITY_KEY | 敏感身份字段的加密与检索 |
| MINIO_ACCESS_KEY、MINIO_SECRET_KEY | 私有对象读写凭据 |
| MINIO_PUBLIC_ENDPOINT | 浏览器可访问的 MinIO 签名地址，Compose 本机默认为 http://localhost:9000 |
| SPRING_PROFILES_ACTIVE | Compose 默认 demo，正式环境指定 prod |
| IDENTITY_ENDPOINT、IDENTITY_SECRET | 正式学校身份验证 HTTPS 接口及验证凭据 |
| IDENTITY_FALLBACK_ENABLED、IDENTITY_EMAIL_DOMAIN | 正式认证服务不可用时，启用校园邮箱降级认证并指定学校邮箱域名 |
| SMTP_HOST、SMTP_PORT、SMTP_FROM | 学校邮件中继主机、端口（默认 587）与获准的发件地址 |
| SMTP_USERNAME、SMTP_PASSWORD | 邮件中继凭据。默认启用 SMTP 登录和 STARTTLS |

启用校园邮箱降级时，将 `IDENTITY_FALLBACK_ENABLED` 设为 `true`，填写学校域名和 SMTP 配置。学生在「个人中心」提交校园身份票据；正式认证服务不可用时，页面会出现「使用校园邮箱认证」。学生向指定域名的邮箱发码并填写 6 位验证码，验证成功后，由审核员核对学号、姓名、学院和邮箱。验证码 10 分钟有效，可在 60 秒后重发，每个账号一小时内最多发送 5 次；同一码连续输错 5 次失效。教学模拟认证仍可使用演示票据。

Windows 用户可从本机演示脚本已生成的 `idea.env` 选用前五个必需变量并设置到当前终端，也可以直接点载 `. ./scripts/start-services.ps1` 导入这些变量。Compose 会覆盖数据库和内部对象存储地址，使用独立的命名卷。

~~~powershell
docker compose up -d --build
docker compose logs app
~~~

访问 `http://localhost:8081`。普通 `docker compose down` 保留命名卷。库版本由 `backend/src/main/resources/db/migration/common` 管理。发布新表或字段时新增版本化 SQL；已执行的迁移保持原校验和。直接运行 JAR 默认是 prod。外部 PostgreSQL 可通过 DB_URL（完整 JDBC 地址）和 DB_USER 配置。

## S2 检索、收藏与咨询

在「逛一逛」中可以按商品名称、描述、类别、成色、价格和交付方式筛选已上架商品。买家登录后，点击商品卡片上的星标可收藏，在「我的收藏」刷新仍可查看。已下架的收藏保留记录，并可移除。

进入商品详情，点击「咨询卖家」发起咨询。卖家从消息中心的咨询列表进入同一会话，双方都可以发送消息、刷新和查看历史记录。其他账号无法读取或回复这段会话。后端启动时 Flyway V5 创建会话和消息表。

## S3 交易闭环

买家在商品详情点击预约按钮。卖家打开「我的订单」查看买家留言，确认交付时间和地点，或填写原因拒单。接单前买家可以取消；卖家超过 24 小时未接单，定时任务每 10 分钟扫描并释放商品。

接单后，卖家登记实际时间、地点、方式并上传 1 至 3 张交付凭证，可单独登记线下收款。买家在订单详情查看凭证并确认收货。商品随订单完成变为已售。双方各有 7×24 小时提交一次评价，商品详情展示卖家的历史成交笔数、评价数和评分。

- 下单与确认收货需要请求头 `Idempotency-Key`。相同账号、操作、请求键和内容在 24 小时内重试时返回首次结果。同键更换内容返回 HTTP 409，未提供键返回 HTTP 400。
- 数据库用条件更新和唯一索引保护同一商品的有效订单。Flyway V6 创建请求回执、交付凭证与访问记录，V7 为 PostgreSQL 建立部分唯一索引。原有订单按原状态保留，有成交留痕的历史订单按该时间计算评价期限。
- 在独立测试库设置 `S3_STRESS=true`，可随 Maven 测试运行 20 轮、每轮 5 个买家的并发下单验收。另设 `RUN_MINIO_TEST=true` 可验证实际凭证上传、授权读取及 15 分钟签名。

买卖双方可以在「我的订单」发起、同意协商终止。已交付的订单，买家在确认收货前可申请退货。卖家拒绝后，管理员在「治理工作台」的「交易纠纷」查看工单并裁定成交或撤销。需要收回实物的商品，须由卖家确认退回并通过上架条件检查，才会重新出现于首页。Flyway V10 保存售后与裁决记录。

学生账号在顶部导航进入「我的商品」：按在售、待审核、已售出、草稿与已下架、已冻结分组查看自己发布的商品。在售商品单独改价立即生效。新收藏默认开启降价提醒，可在「我的收藏」关闭。草稿、已驳回与已下架商品只保留「编辑」，点进去会跳到「发布闲置」页并自动载入该商品，补传实物照片后在同一页保存并提交审核（提交审核要求 1 至 9 张图片）。买家申请退货后，页面上方的「售后待处理」列出对应订单与退货理由，卖家可以同意退货、拒绝并转交裁决，或在收到退回实物后确认退回，商品随即回到可预约列表。

## S4 举报、处置与申诉

已认证学生可在商品详情点击「举报商品」，选择虚假信息、违禁物品、诈骗、骚扰或侵权，填写事实描述并上传 1 至 3 张证据截图。同一举报人对同一对象 24 小时内重复提交会被拒绝（BR-12）。被举报人会收到知情通知，通知与所有对外展示都不含举报人身份，举报时间只精确到日。

提交举报和执行处置都需要 `Idempotency-Key`。同一用户在 24 小时内重试相同请求会收到首次响应，重复点击只生成一张举报单或处置单。同键修改内容返回 409，缺少键返回 400。

管理员从「治理工作台 → 统计看板」按日期、分类查看商品、订单、治理和学生账号数据，可导出 CSV。上架、成交和取消按事件发生时间统计，库存和账号状态反映当前值。审核员只能查看本人审核量。Flyway V11 保存统计导出记录。

治理流程按 SMRP-01 落地：

- 审核员在「治理工作台」领取举报（待受理 → 核实中）并记录领取人；证据不足时可要求补充，举报退回待受理并告知举报人所缺材料（ST-35）。默认不设补证期限，举报人可补交材料，审核员也可点击「继续核实」。如团队确认期限，可设置 `REPORT_SUPPLEMENT_DAYS` 为正整数（天），重启后对新发起的补证要求生效。已有补证要求保留原期限。
- 审核员只提交「核实建议」（驳回或不构成违规、建议处置类型与 BR/FR 依据），不能执行封禁；由管理员执行警告、下架商品（7 天）、限制发布与咨询（30 天）或封禁账号，并强制填写依据条目与理由。
- 处置写 `sanction` 留痕（处置编号、类型、依据、执行人、时间、起止期限）。下架只冻结对应商品；限权与封禁会冻结该卖家全部在售商品，封禁还会把未完成订单标记为「待人工处理」，并按 Q-17 重算账号状态。
- 被处置人可在生效后 7 天内申诉一次。申诉由另一位管理员复核：维持或改判；改判会撤销处置并按「无有效占用、无其他未到期处置、其余上架条件成立」重算商品为已上架或已被预订，同时留痕到 `item_restore_log`。
- 定时任务每 10 分钟扫描：7 天无申诉自动生效归档、处置期限到期解除、有截止时间的补证到期后重新开放领取，通知举报人并保留处理记录，由工作人员核实。

主要接口：`/api/reports`（提交、我的举报、详情、申诉、补充证据、证据上传）、`/api/me/sanctions`、`/api/me/appeals`、`/api/admin/reports*`（列表、详情、证据查看留痕、领取、要求补充、核实建议、驳回、处置）、`/api/admin/sanctions`、`/api/admin/appeals`、`/api/admin/appeals/{id}/review`、`/api/admin/statistics` 与 `/api/admin/statistics.csv`。

封禁账号仍可登录查看本人处置并发起申诉（其余业务权限由 JWT 过滤器收回）。举报证据只有审核员与管理员可查看，每次查看写入 `report_evidence_view` 审计；按架构 11.6「证据仅供审核员查看、禁止导出」，本迭代不提供证据导出，仅提供不含个人信息的汇总统计 CSV。FR-09-11 的诈骗纠纷工单在需求中标注 AS-04 待确认，暂未实现。

## S5 通知与本地验收

通知补偿按商品、订单、举报的状态分别保存扫描位置（Flyway V16）。每轮每种状态默认读取最多 300 条，下轮从上次的位置继续。扫完一轮后回到起点，因此已越过位置的记录后续发生状态变化，也可以再次核对。重复扫描沿用业务事件的去重键。

V17 升级时会把尚未核验邮箱的旧人工待审申请退回补码，并记录状态变化。已完成的人工审核保留原结果。

登录后点击顶部铃铛，进入「通知中心」查看订单和审核的站内消息。历史交易与审核记录、买卖双方的商品咨询各有独立入口。Flyway V9 在后端启动时创建通知、待投递事件及定时任务记录三张表。首次安装使用协作分支的 V9。已经运行过任一版本 V9 的数据库会自动匹配原始脚本和校验和，然后升级到共同的 V10 至 V17。V15 区分开放补证和普通待受理，保留升级前未完成的限期补证。V14 为商品举报保存标题，已有举报会回填当前可查到的商品名。举报人在铃铛的「交易与审核记录」中点击「去补充证据」，可直接查看审核员的说明并提交材料。订单通知可直接打开对应订单。V13 为举报单增加补证理由，新发出的补证通知和举报人的补交窗口会显示审核员填写的说明。V12 会校验已有审核记录。如果升级提示违反 `ck_audit_rejection_reason`，可先执行下面的查询，按审核原始记录补齐理由后重新启动。

~~~sql
SELECT id, item_id, auditor_id, created_at
FROM audit_record
WHERE NOT approved
  AND (reject_reason IS NULL OR length(regexp_replace(reject_reason, '^[\s　]+$', '')) = 0);
~~~

为端到端测试启动一个使用独立 PostgreSQL 数据库和 MinIO 测试桶的 demo 实例。在项目根目录执行以下命令，把端口改成该实例的实际端口。脚本会注册测试账号，用预置的演示买家及卖家完成一笔真实交易，并校验通知投递与已读状态。测试结果写入 `evidence/s5/smoke`。

~~~powershell
.\scripts\s5-smoke.ps1 -BaseUrl http://127.0.0.1:8081
~~~

### Windows 单机备份与恢复

本机启动脚本把 PostgreSQL 16 集群放在 `postgres`，MinIO 单盘对象与桶元数据放在 `objects`，登录、身份加密及存储凭据保存在 `settings.json`。请在维护窗口先停止该实例的应用和 MinIO，并用 `pg_ctl -D <该实例的 postgres 目录> -m fast -w stop` 正常关闭数据库。保持三者停机至备份完成。在 PowerShell 中执行下例，先创建备份和恢复目录的父目录。

~~~powershell
$data = Join-Path $env:LOCALAPPDATA 'campus-trade-demo'
$archive = 'D:\Campus Backups\snapshot-001'
$restore = 'D:\Campus Recovery\demo-001'
.\scripts\s5-store-snapshot.ps1 -Mode Backup -DataRoot $data -BackupRoot $archive -ServicesStopped
.\scripts\s5-store-snapshot.ps1 -Mode Restore -BackupRoot $archive -DataRoot $restore
~~~

每次选择尚不存在的新目录。恢复脚本先核验数据库、对象归档和配置各自的 SHA-256，再解包到临时目录，全部成功后才发布目标目录。备份含明文密钥，脚本将目录权限限定为运行账户。离机存放时使用加密介质。恢复主机使用兼容的 Windows PostgreSQL 16 与相同版本的 MinIO；保留原实例通过环境另行配置的外部认证等参数。恢复标准本机配置后，确认原端口空闲，在同一 PowerShell 会话中用 `. .\scripts\start-services.ps1 -DataRoot $restore` 启动数据服务并加载恢复的配置，再启动应用 JAR。上述命令适用于本仓库的本地单盘部署。

### 独立部署演练

运行 `.\scripts\s5-clean-deploy.ps1` 会构建前后端，在新建的临时目录及回环端口初始化独立演示实例。端到端交易完成后，脚本另建一笔仍占用商品的订单、一条有效处置及一封未读通知，停服备份，再从新目录启动恢复的实例。它会逐字段对照原业务记录，并通过签名链接重新读取商品图与举报证据，核对实际文件的 SHA-256。输出中的 `business-records.json.verified.json` 含两次读取结果。已有 JAR 时可单独复演存储与业务验收。

~~~powershell
.\scripts\s5-clean-deploy.ps1 -Jar '.\backend\target\campus-trade-0.1.0.jar' -SkipFrontend
~~~

## 回归验证

~~~powershell
cd backend
mvn test '-DforkCount=0'
cd ../frontend
pnpm build
~~~

默认 JUnit 使用 H2，运行公共迁移及 H2 对应的唯一约束。要在 PostgreSQL 上跑回归，请使用独立的空测试库，通过 SPRING_DATASOURCE_URL、SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD 指向该库。启用真实对象存储测试时设置 RUN_MINIO_TEST=true，并提供 MinIO 连接变量。

要复验接单与超时取消的竞争、同一卖家接近上架上限时的并发审核，在独立 PostgreSQL 测试库设置 `PG_CONCURRENCY=true`；另设 `S3_STRESS=true` 开启多人抢单。两组新增测试各运行 20 轮，每轮 5 个独立数据库连接，原始数据保存到 `backend/target/concurrency`。仓库内 `evidence/concurrency` 的 TSV 列依次为开始时间（UTC）、轮次、操作、PostgreSQL 连接进程编号和结果。

本次 S1 在 PostgreSQL 16.6 和本机 MinIO 上完成了 24 项后端测试。另用独立数据库从注册开始，依次完成学生认证、修改资料、保存草稿、上传实物图、驳回、修改并重审上架。停止并重新启动 Java 进程后，用同一账号确认商品编号、价格、图片内容、驳回原因、审核结果和通知已读状态均保留。

旧版 H2 内存实例中的数据需要在关闭旧进程前单独导出。本项目的 Flyway 脚本负责 PostgreSQL 表结构升级，不会自动复制旧实例中的业务数据。
