-- ============================================================================
-- S5 通知与任务留痕建表脚本（event_outbox / notification / scheduled_task_log）
--
-- 说明：
--   1. 本分支的 demo（H2 内存库）由 JPA 自动建表（ddl-auto=create-drop），不需要执行本脚本；
--   2. MySQL / PostgreSQL 部署、以及 S1 的 Flyway 接入，使用下面第 1、2 节的 DDL；
--   3. 字段名与 JPA 实体（OutboxEvent / Notification / TaskRunLog）的默认驼峰转下划线映射一致；
--   4. 本分支不占用 Flyway 版本号：S1 落地后把本文件内容纳入
--      db/migration/{postgresql,h2}/V{n}__s5_notification_outbox.sql 即可。
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. PostgreSQL（架构 ADR-03：验收环境唯一数据库）
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS event_outbox (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    dedupe_key      VARCHAR(200) NOT NULL,
    event_type      VARCHAR(60)  NOT NULL,
    transition_code VARCHAR(20),
    aggregate_type  VARCHAR(30)  NOT NULL,
    aggregate_id    VARCHAR(64)  NOT NULL,
    recipient_id    VARCHAR(36)  NOT NULL,
    title           VARCHAR(120) NOT NULL,
    content         VARCHAR(1000) NOT NULL,
    payload         VARCHAR(2000),
    status          VARCHAR(20)  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL,
    last_error      VARCHAR(500),
    created_at      TIMESTAMP(6) NOT NULL,
    updated_at      TIMESTAMP(6) NOT NULL,
    delivered_at    TIMESTAMP(6),
    CONSTRAINT uk_event_outbox_dedupe UNIQUE (dedupe_key)
);
CREATE INDEX IF NOT EXISTS idx_event_outbox_due ON event_outbox (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_event_outbox_created ON event_outbox (created_at);

CREATE TABLE IF NOT EXISTS notification (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    event_id        VARCHAR(36)  NOT NULL,
    recipient_id    VARCHAR(36)  NOT NULL,
    template_code   VARCHAR(60)  NOT NULL,
    transition_code VARCHAR(20),
    title           VARCHAR(120) NOT NULL,
    content         VARCHAR(1000) NOT NULL,
    ref_type        VARCHAR(30)  NOT NULL,
    ref_id          VARCHAR(64)  NOT NULL,
    channel         VARCHAR(20)  NOT NULL,
    read_flag       BOOLEAN      NOT NULL DEFAULT FALSE,
    read_at         TIMESTAMP(6),
    created_at      TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_notification_event_recipient UNIQUE (event_id, recipient_id, template_code)
);
CREATE INDEX IF NOT EXISTS idx_notification_recipient_created ON notification (recipient_id, created_at);
CREATE INDEX IF NOT EXISTS idx_notification_recipient_unread ON notification (recipient_id, read_flag);

CREATE TABLE IF NOT EXISTS scheduled_task_log (
    id          VARCHAR(36)  NOT NULL PRIMARY KEY,
    task_name   VARCHAR(120) NOT NULL,
    run_key     VARCHAR(120) NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    attempts    INTEGER      NOT NULL DEFAULT 1,
    started_at  TIMESTAMP(6) NOT NULL,
    finished_at TIMESTAMP(6),
    message     VARCHAR(500),
    CONSTRAINT uk_scheduled_task_run UNIQUE (task_name, run_key)
);
CREATE INDEX IF NOT EXISTS idx_scheduled_task_started ON scheduled_task_log (started_at);

-- ---------------------------------------------------------------------------
-- 2. MySQL（现有 scripts/start-mysql.ps1 的 mysql profile 使用）
-- ---------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS event_outbox (
    id              VARCHAR(36)  NOT NULL,
    dedupe_key      VARCHAR(200) NOT NULL,
    event_type      VARCHAR(60)  NOT NULL,
    transition_code VARCHAR(20)  NULL,
    aggregate_type  VARCHAR(30)  NOT NULL,
    aggregate_id    VARCHAR(64)  NOT NULL,
    recipient_id    VARCHAR(36)  NOT NULL,
    title           VARCHAR(120) NOT NULL,
    content         VARCHAR(1000) NOT NULL,
    payload         VARCHAR(2000) NULL,
    status          VARCHAR(20)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6)  NOT NULL,
    last_error      VARCHAR(500) NULL,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    delivered_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_outbox_dedupe (dedupe_key),
    KEY idx_event_outbox_due (status, next_attempt_at),
    KEY idx_event_outbox_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS notification (
    id              VARCHAR(36)  NOT NULL,
    event_id        VARCHAR(36)  NOT NULL,
    recipient_id    VARCHAR(36)  NOT NULL,
    template_code   VARCHAR(60)  NOT NULL,
    transition_code VARCHAR(20)  NULL,
    title           VARCHAR(120) NOT NULL,
    content         VARCHAR(1000) NOT NULL,
    ref_type        VARCHAR(30)  NOT NULL,
    ref_id          VARCHAR(64)  NOT NULL,
    channel         VARCHAR(20)  NOT NULL,
    read_flag       BIT(1)       NOT NULL DEFAULT b'0',
    read_at         DATETIME(6)  NULL,
    created_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_event_recipient (event_id, recipient_id, template_code),
    KEY idx_notification_recipient_created (recipient_id, created_at),
    KEY idx_notification_recipient_unread (recipient_id, read_flag)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS scheduled_task_log (
    id          VARCHAR(36)  NOT NULL,
    task_name   VARCHAR(120) NOT NULL,
    run_key     VARCHAR(120) NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    attempts    INT          NOT NULL DEFAULT 1,
    started_at  DATETIME(6)  NOT NULL,
    finished_at DATETIME(6)  NULL,
    message     VARCHAR(500) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scheduled_task_run (task_name, run_key),
    KEY idx_scheduled_task_started (started_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
