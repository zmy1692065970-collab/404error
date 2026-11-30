package com.campus.trade.api;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/me/notifications")
public class NotificationController {
    private final JdbcTemplate db;

    public NotificationController(JdbcTemplate db) {
        this.db = db;
    }

    public record Notice(
            long id,
            String type,
            String targetId,
            String title,
            String state,
            String reason,
            LocalDateTime createdAt,
            boolean canSupplement,
            boolean read) {}

    @GetMapping
    public ApiResponse<?> inbox(
            Authentication user, @RequestParam(defaultValue = "0") long before) {
        return ApiResponse.ok(
                db.query(
                        """
                        SELECT n.*, i.title, CASE WHEN r.status = 'PENDING' AND r.evidence_requested
                            AND (r.evidence_deadline IS NULL OR r.evidence_deadline >= ?)
                            AND (n.state = 'EVIDENCE_REQUIRED' OR (n.state = 'PENDING' AND n.reason LIKE '请在 %日内补充证据%')) THEN true ELSE false END AS can_supplement
                        FROM s1_notification n
                        LEFT JOIN report_ticket r ON n.entity_type = 'REPORT' AND n.entity_id = r.id
                            AND r.reporter_id = n.recipient_id
                        LEFT JOIN order_ticket o ON n.entity_type = 'ORDER' AND o.id = n.entity_id
                        LEFT JOIN item i ON i.id = CASE WHEN n.entity_type = 'ITEM' THEN n.entity_id ELSE o.item_id END
                        WHERE n.recipient_id = ? AND n.id < ? ORDER BY n.id DESC LIMIT 50
                        """,
                        (rows, index) ->
                                new Notice(
                                        rows.getLong("id"),
                                        rows.getString("entity_type"),
                                        rows.getString("entity_id"),
                                        rows.getString("title"),
                                        rows.getString("state"),
                                        rows.getString("reason"),
                                        rows.getTimestamp("created_at").toLocalDateTime(),
                                        rows.getBoolean("can_supplement"),
                                        rows.getTimestamp("read_at") != null),
                        LocalDateTime.now(),
                        user.getName(),
                        before > 0 ? before : Long.MAX_VALUE));
    }

    @PutMapping("/{id}/read")
    public ApiResponse<?> markRead(Authentication user, @PathVariable long id) {
        int updated =
                db.update(
                        """
                        UPDATE s1_notification SET read_at = COALESCE(read_at, CURRENT_TIMESTAMP)
                        WHERE id = ? AND recipient_id = ?
                        """,
                        id,
                        user.getName());
        if (updated == 0) throw BusinessError.missing("通知不存在");
        return ApiResponse.ok();
    }
}
