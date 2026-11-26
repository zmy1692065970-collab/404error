package com.campus.trade.service;

import com.campus.trade.notify.TransitionNotices;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class StateHistory {
    private final JdbcTemplate db;
    private final TransitionNotices notices;

    public StateHistory(JdbcTemplate db, TransitionNotices notices) {
        this.db = db;
        this.notices = notices;
    }

    /** 使用调用者事务。业务状态未提交时，审核记录和收件箱也不能提前可见。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            String entityType,
            String entityId,
            String oldState,
            String newState,
            String actorId,
            String reason) {
        String type = entityType.toUpperCase(Locale.ROOT);
        db.update(
                """
INSERT INTO state_transition_log(entity_type, entity_id, previous_state, next_state, actor_id, reason)
VALUES (?, ?, ?, ?, ?, ?)
""",
                type,
                entityId,
                oldState,
                newState,
                actorId == null ? "SYSTEM" : actorId,
                reason);
        notices.record(type, entityId, newState);
        if ("ITEM".equals(type)
                && "PENDING_REVIEW".equals(oldState)
                && ("LISTED".equals(newState) || "REJECTED".equals(newState))) {
            db.update(
                    """
INSERT INTO s1_notification(recipient_id, entity_type, entity_id, state, reason)
SELECT seller_id, 'ITEM', id, ?, ? FROM item WHERE id = ?
""",
                    newState,
                    reason,
                    entityId);
        } else if ("ORDER".equals(type)) {
            // 超时同时告知双方；用户触发的流转告知对方。
            db.update("""
                    INSERT INTO s1_notification(recipient_id, entity_type, entity_id, state, reason)
                    SELECT u.id, 'ORDER', o.id, ?, ? FROM order_ticket o
                    JOIN user_account u ON u.id IN (o.buyer_id, o.seller_id)
                    WHERE o.id = ? AND u.id <> ?
                    """, newState, reason, entityId, actorId);
        } else if ("ACCOUNT".equals(type)) {
            db.update(
                    """
INSERT INTO s1_notification(recipient_id, entity_type, entity_id, state, reason)
VALUES (?, 'ACCOUNT', ?, ?, ?)
""",
                    entityId,
                    entityId,
                    newState,
                    reason);
        }
    }
}
