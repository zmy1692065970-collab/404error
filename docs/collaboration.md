# 仓库结构与协作规范

**一句话**：`main` 是唯一的集成主线；所有改动从 `main` 拉短期分支开发，经 PR 评审后合并回去。历史实验分支全部保留，不删除、不改名。

## 1. 目录说明

| 路径 | 内容 |
| --- | --- |
| `backend/` | Spring Boot 后端（Java 17、JPA、Flyway、PostgreSQL、MinIO） |
| `frontend/` | Vue 3 + Element Plus 前端 |
| `database/` | 初始化脚本与演示数据 |
| `deploy/` | 容器与部署相关文件 |
| `scripts/` | 启动、冒烟、备份/恢复脚本 |
| `docs/` | 团队总纲、需求分析、测试报告、接口清单、验收与工作记录 |
| `evidence/` | 验收证据（冒烟 JSON、备份、部署记录） |
| `软件需求：校园二手交易与物品流转平台/` | 需求规格说明书、架构方案、图表源文件与绘图工具 |
| `工作包分工明细.xlsx`、`create_workpackages_excel.py` | 分工与工作包表格 |
| `campus-trade-v1.zip`、`.upload-to-github/` | 历史打包产物，保留不改 |

> 旧的 `campus-trade-server/`（早期课程脚手架）已于 2026-11-29 从 `main` 移除；需要查旧 SQL 或设计说明时，可在 `archive/main-2026-11-29` 分支或重构前的提交 `3dc1534` 中找到。

## 2. 分支约定

- `main`：受保护，只接受 PR 合并；禁止 force push。
- 功能：`feat/<模块>-<简述>`，例如 `feat/s3-return-reminder`。
- 修复：`fix/<模块>-<简述>`，例如 `fix/order-idempotency`。
- 文档：`docs/<简述>`；杂务：`chore/<简述>`。
- 旧分支（`codex/*`、`practice/*`、`exp-diary`、`feature/*`、`新分支２`）全部保留作历史。
- `archive/main-2026-11-29`：重构前 `main`（`3dc1534`）的快照，随时可查旧内容。

合并方式：小改动用 squash merge；跨模块或需要保留历史的用 merge commit。合并后删除自己的短期分支即可，旧分支不动。

## 3. 开发流程

1. `git switch main && git pull --ff-only`
2. `git switch -c feat/xxx`
3. 开发并在本地跑完验证（见下）
4. 推送分支、开 PR，至少 1 人 review
5. 合并后在 `docs/工作记录-YYYY-MM-DD.md` 或对应验收文档补一条记录

## 4. 本地验证

~~~powershell
cd backend
mvn -B clean test

cd ../frontend
pnpm install --frozen-lockfile
pnpm build
~~~

- 后端基线：58 个用例、0 失败、5 跳过（跳过的是需要真实 MinIO/S3 的用例）。
- 切分支后先 `mvn clean`：`target/classes` 里残留的旧 Flyway 迁移会和当前分支的迁移撞版本号。
- 本机若 `pnpm build` 报 `[vite:esbuild-transpile] remove ...: Access is denied.`，把 `TMPDIR`、`TEMP`、`TMP` 都指向 `frontend/.tmp` 再构建（详见 `README.md`）。

## 5. 提交信息

`feat|fix|docs|test|chore(scope): 中文简述`，一次提交只做一件事；数据库迁移文件名一旦合入 `main` 不再修改。

## 6. 文档索引

- `docs/team-charter.md`：团队理念、成员与分工（原根目录 `Readme.md`）。
- `docs/测试报告-S1-S5.md`、`docs/接口测试情况-S1-S5.xlsx`：测试与接口覆盖。
- `docs/售后验收记录.md`：S3 交付/收货/退货/纠纷验收。
- `docs/工作记录-*.md`：按日期的集成与验收记录。
- 需求与架构：`软件需求：校园二手交易与物品流转平台/` 下的规格说明书与架构方案。

## 7. 主线重构说明

2026-11-29 将原先只有文档的 `main` 与 `codex/after-sales`（含 S1–S5 代码）合并为双 parent 合并提交：父提交分别是旧 `main`（`3dc1534`）与 `codex/after-sales`（`20fd4db`）。根目录 `Readme.md` 改名为 `docs/team-charter.md`，避免与代码的 `README.md` 在 Windows 上大小写冲突。合并后主树共 658 个文件，两份历史都可在 `git log` 中追溯。
