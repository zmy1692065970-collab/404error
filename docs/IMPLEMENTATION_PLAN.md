# 校园集市首版 Implementation Plan

> 历史快照：本文件记录首版交付时的架构和覆盖情况。S1 的运行环境、数据迁移与启动方式以项目根 README.md 及版本化 SQL 为准。

> **For agentic workers:** Use subagent-driven-development in this session, with separate backend/frontend ownership and integration review.

**Goal:** 交付可运行、可修改、有真实持久化交易流程的校园二手平台。

**Architecture:** backend/ Spring Boot REST API；frontend/ Vue SPA；database/ 原始数据库及增补迁移；scripts/ Windows 启动工具。

**Tech Stack:** Java 17, Spring Boot 3.3.5, Spring Data JPA（首版实现），MyBatis-Plus 3.5.7（迁移预留），Lombok 1.18.34, MySQL 8, Vue 3.5, Element Plus 2.8, Vite 5.4, pnpm 9.

## Global Constraints

- 需求优先采用独立 V2.5 文档；全部上架先审核。
- 禁止自动购买、在线支付、真实身份认证的虚假宣称。
- 首版演示数据与 MySQL 模式分离；密码哈希与角色归属在服务端验证。
- 已安装 Node 24 与 Maven 3.10，可用于本机验证；项目声明 Node 20 LTS / Maven 3.9 兼容目标。

## Task 1: 后端交易系统

- [ ] 配置精确依赖、H2 demo 与 MySQL profiles。
- [ ] 先写并运行覆盖审核、并发下单、交付确认、越权、重复评价的集成测试，再实现业务。
- [ ] 实现登录注册、目录、商品、收藏、咨询、订单、评价、通知、举报、后台接口。
- [ ] 执行 mvn test/package，记录测试结果。

## Task 2: 前端完整交互

- [ ] 建立 Vue + Element Plus 应用及 API 客户端，遵守 docs/API.md。
- [ ] 实现首页搜索筛选、商品详情、登录注册、发布、我的收藏、消息、订单、个人资料与后台。
- [ ] 执行 pnpm install/build，并在浏览器检查桌面和手机、错误和空状态。

## Task 3: 集成与交付

- [ ] 原始 SQL 保留，增补兼容性迁移，补齐本地启动与 MySQL 切换说明。
- [ ] 启动实际应用验证关键 API 与浏览器交互，修正接口差异。
- [ ] 独立审查并修复首版关键缺陷，提供已完成范围与后续范围。

