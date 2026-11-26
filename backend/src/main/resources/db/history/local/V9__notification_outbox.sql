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
