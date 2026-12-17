package com.campus.trade.notify;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 业务写入随原事务提交，补偿扫描和运维自检单独提交。 */
@Component
public class OutboxWriter {
    private final JdbcTemplate db;

    public OutboxWriter(JdbcTemplate db) {
        this.db = db;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean write(NotificationDraft draft) {
        return insert(draft);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean writeInTransaction(NotificationDraft draft) {
        return insert(draft);
    }

    private boolean insert(NotificationDraft draft) {
        // 重复的唯一键由数据库忽略。长度、非空等存储错误仍会使交易回滚。
        LocalDateTime now = LocalDateTime.now();
        return db.update("""
                INSERT INTO event_outbox (id, dedupe_key, event_type, transition_code, aggregate_type,
                    aggregate_id, recipient_id, title, content, payload, status, attempts,
                    next_attempt_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, UUID.randomUUID().toString(), draft.dedupeKey(), draft.eventType(), draft.transitionCode(),
                draft.aggregateType(), draft.aggregateId(), draft.recipientId(), draft.title(),
                draft.content(), draft.payload(), now, now, now) == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyOnce(String type, String aggregateType, String id, String recipient,
                           String occurrence, String title, String content) {
        insert(new NotificationDraft(NotificationDraft.key(type, id, recipient, occurrence), type, null,
                aggregateType, id, recipient, title, content, "{}"));
    }
}
