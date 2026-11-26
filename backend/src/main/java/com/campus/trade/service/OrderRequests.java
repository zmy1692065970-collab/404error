package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.function.Supplier;

/** 请求键、返回快照与订单变更同事务提交。业务失败时占位也会回滚。 */
@Service
public class OrderRequests {
    private record Receipt(String hash, String value, LocalDateTime expiry) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public OrderRequests(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional
    public JsonNode run(String actor, String key, String operation, Object payload, Supplier<?> action) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw BusinessError.input("请提供有效的 Idempotency-Key 请求键（最多 128 位）");
        }
        try {
            // JSON 对象中字段顺序不影响语义；数组顺序、值和类型仍参与摘要。
            Object normalized = json.convertValue(payload, Object.class);
            String hash = ImageContent.hash(json.writer(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsBytes(normalized));
            LocalDateTime now = LocalDateTime.now();
            Receipt prior = claim(actor, operation, key, hash, now);
            if (prior != null && prior.expiry().isAfter(now)) {
                if (!hash.equals(prior.hash())) throw BusinessError.conflict("同一请求键的内容已改变");
                return json.readTree(prior.value());
            }
            JsonNode result = json.valueToTree(action.get());
            db.update("""
                    UPDATE order_request SET result_json=?, payload_hash=?, expires_at=?
                    WHERE actor_id=? AND operation=? AND request_key=?
                    """, json.writeValueAsString(result), hash, now.plusHours(24), actor, operation, key);
            return result;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法保存订单回执", ex);
        }
    }

    private Receipt claim(String actor, String operation, String key, String hash, LocalDateTime now) {
        while (db.update("""
                INSERT INTO order_request(actor_id, operation, request_key, payload_hash, expires_at)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, actor, operation, key, hash, now.plusHours(24)) == 0) {
            var rows = db.query("""
                    SELECT payload_hash, result_json, expires_at FROM order_request
                    WHERE actor_id=? AND operation=? AND request_key=? FOR UPDATE
                    """, (r, i) -> new Receipt(r.getString(1), r.getString(2),
                    r.getObject(3, LocalDateTime.class)), actor, operation, key);
            if (!rows.isEmpty()) return rows.get(0);
            // 清理任务刚刚移除了过期键，重新获取占位后才允许执行业务。
        }
        return null;
    }

    @Scheduled(fixedDelay = 3600000)
    public void purgeExpired() {
        db.update("DELETE FROM order_request WHERE expires_at < CURRENT_TIMESTAMP");
    }
}
