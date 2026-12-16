-- S5 通知与定时任务留痕：站内信发件箱、站内信收件箱、定时任务执行日志。
-- 说明：S5 分支最初以 ddl-auto=create-drop / update 运行，未纳入 Flyway；
-- 合并到以 Flyway 管理表结构的 codex 分支后，必须由迁移脚本建表，否则 JPA validate 启动失败
-- （Schema-validation: missing table [event_outbox]）。本脚本同时兼容 PostgreSQL 与 H2(PostgreSQL 模式)。

-- 1. 事件发件箱：一条事件 = 一个接收人，dedupe_key 全表唯一保证同一业务事实只投递一次。
CREATE TABLE event_outbox (
    id varchar(36) PRIMARY KEY,
    dedupe_key varchar(200) NOT NULL,
    event_type varchar(60) NOT NULL,
    transition_code varchar(20),
    aggregate_type varchar(30) NOT NULL,
    aggregate_id varchar(64) NOT NULL,
    recipient_id varchar(36) NOT NULL,
    title varchar(120) NOT NULL,
    content varchar(1000) NOT NULL,
    payload varchar(2000),
    status varchar(20) NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamp NOT NULL,
    last_error varchar(500),
    created_at timestamp NOT NULL,
    updated_at timestamp NOT NULL,
    delivered_at timestamp,
    CONSTRAINT uk_event_outbox_dedupe UNIQUE (dedupe_key)
);

CREATE INDEX idx_event_outbox_due ON event_outbox (status, next_attempt_at);
CREATE INDEX idx_event_outbox_created ON event_outbox (created_at);

-- 2. 站内信：消费侧幂等由 (event_id, recipient_id, template_code) 唯一约束保证。
CREATE TABLE notification (
    id varchar(36) PRIMARY KEY,
    event_id varchar(36) NOT NULL,
    recipient_id varchar(36) NOT NULL,
    template_code varchar(60) NOT NULL,
    transition_code varchar(20),
    title varchar(120) NOT NULL,
    content varchar(1000) NOT NULL,
    ref_type varchar(30) NOT NULL,
    ref_id varchar(64) NOT NULL,
    channel varchar(20) NOT NULL,
    read_flag boolean NOT NULL DEFAULT FALSE,
    read_at timestamp,
    created_at timestamp NOT NULL,
    CONSTRAINT uk_notification_event_recipient UNIQUE (event_id, recipient_id, template_code)
);

CREATE INDEX idx_notification_recipient_created ON notification (recipient_id, created_at);
CREATE INDEX idx_notification_recipient_unread ON notification (recipient_id, read_flag);

-- 3. 定时任务留痕：(task_name, run_key) 唯一，用于防重入、幂等与失败补偿重跑。
CREATE TABLE scheduled_task_log (
    id varchar(36) PRIMARY KEY,
    task_name varchar(120) NOT NULL,
    run_key varchar(120) NOT NULL,
    status varchar(20) NOT NULL,
    attempts integer NOT NULL DEFAULT 1,
    started_at timestamp NOT NULL,
    finished_at timestamp,
    message varchar(500),
    CONSTRAINT uk_scheduled_task_run UNIQUE (task_name, run_key)
);

CREATE INDEX idx_scheduled_task_started ON scheduled_task_log (started_at);
