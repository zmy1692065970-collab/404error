package com.campus.trade.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 治理相关站内通知。调用方负责保证文案不含举报人身份、学号、联系方式或证据地址。
 */
@Service
public class GovernanceNotifier {
    private static final int MAX_REASON = 1800;

    private final JdbcTemplate db;

    public GovernanceNotifier(JdbcTemplate db) {
        this.db = db;
    }

    public void notify(String recipientId, String entityId, String state, String reason) {
        if (recipientId == null || recipientId.isBlank()) return;
        String text = reason == null ? null : reason.substring(0, Math.min(reason.length(), MAX_REASON));
        db.update(
                """
                INSERT INTO s1_notification(recipient_id, entity_type, entity_id, state, reason)
                VALUES (?, 'REPORT', ?, ?, ?)
                """,
                recipientId,
                entityId,
                state,
                text);
    }
}
