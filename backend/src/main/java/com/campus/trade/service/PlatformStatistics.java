package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.*;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class PlatformStatistics {
    private final NamedParameterJdbcTemplate db;

    public PlatformStatistics(NamedParameterJdbcTemplate db) { this.db = db; }

    public record Range(LocalDate from, LocalDate to, String categoryId) {
        public Range {
            if (categoryId != null && categoryId.length() > 255) throw BusinessError.input("分类编号过长");
            if (from != null && to != null && from.isAfter(to)) throw BusinessError.input("开始日期晚于结束日期");
        }
        String filter(String timeColumn, boolean categorized) {
            String sql = "";
            if (timeColumn != null && from != null) sql += " AND " + timeColumn + " >= :start";
            if (timeColumn != null && to != null) sql += " AND " + timeColumn + " < :end";
            if (categorized && categoryId != null && !categoryId.isBlank()) sql += " AND i.category_id = :category";
            return sql;
        }
        MapSqlParameterSource parameters() {
            return new MapSqlParameterSource("category", categoryId)
                    .addValue("start", from == null ? null : from.atStartOfDay())
                    .addValue("end", to == null ? null : to.plusDays(1).atStartOfDay());
        }
    }

    private static final String ITEMS = " FROM item i WHERE 1=1";
    private static final String ORDERS = " FROM order_ticket o JOIN item i ON i.id=o.item_id WHERE 1=1";
    private static final String USERS = " FROM user_account u WHERE u.role='STUDENT'";
    private static final String REPORTS = " FROM report_ticket r LEFT JOIN item i ON i.id=r.reported_item_id WHERE 1=1";
    private static final String SANCTIONS = " FROM sanction s JOIN report_ticket r ON r.id=s.report_id LEFT JOIN item i ON i.id=r.reported_item_id WHERE 1=1";
    private static final String APPEALS = " FROM appeal a JOIN report_ticket r ON r.id=a.report_id LEFT JOIN item i ON i.id=r.reported_item_id WHERE 1=1";

    private long count(String source, Range range, String timeColumn, boolean categorized) {
        return db.queryForObject("SELECT count(*)" + source + range.filter(timeColumn, categorized), range.parameters(), Long.class);
    }

    private Map<String, Long> states(String column, Enum<?>[] values, String source, Range range, String time, boolean categorized) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Enum<?> status : values) counts.put(status.name(), 0L);
        db.query("SELECT " + column + ", count(*)" + source + range.filter(time, categorized) + " GROUP BY " + column,
                range.parameters(), row -> { counts.put(row.getString(1), row.getLong(2)); });
        counts.put("total", counts.values().stream().mapToLong(Long::longValue).sum());
        return counts;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Map<String, Long>> query(Range range, String actor, boolean admin) {
        Map<String, Map<String, Long>> result = new LinkedHashMap<>();
        var review = db.queryForObject("SELECT count(*) FROM audit_record a JOIN item i ON i.id=a.item_id WHERE a.auditor_id=:actor"
                + range.filter("a.created_at", true), range.parameters().addValue("actor", actor), Long.class);
        result.put("review", Map.of("reviewed", review));
        if (!admin) return result;

        var items = states("i.status", ItemStatus.values(), ITEMS, range, null, true);
        // Count the item's first approved listing. Legacy imports may only carry listed_at.
        String firstListed = "coalesce((SELECT min(a.created_at) FROM audit_record a WHERE a.item_id=i.id AND a.approved=true), i.listed_at)";
        items.put("newListings", count(ITEMS + " AND " + firstListed + " IS NOT NULL", range, firstListed, true));
        result.put("items", items);
        var orders = states("o.status", OrderStatus.values(), ORDERS, range, null, true);
        orders.put("created", count(ORDERS, range, "o.created_at", true));
        orders.put("completed", count(ORDERS + " AND o.completed_at IS NOT NULL", range, "o.completed_at", true));
        orders.put("cancelled", count(ORDERS + " AND o.cancelled_at IS NOT NULL", range, "o.cancelled_at", true));
        orders.put("disputed", count(" FROM dispute_ticket d JOIN order_ticket o ON o.id=d.order_id JOIN item i ON i.id=o.item_id WHERE 1=1", range, "d.opened_at", true));
        result.put("orders", orders);
        var reports = states("r.status", ReportStatus.values(), REPORTS, range, "r.created_at", true);
        reports.put("claimed", count(" FROM state_transition_log h JOIN report_ticket r ON r.id=h.entity_id LEFT JOIN item i ON i.id=r.reported_item_id"
                + " WHERE h.entity_type='REPORT' AND h.previous_state='PENDING' AND h.next_state='VERIFYING'", range, "h.created_at", true));
        result.put("reports", reports);
        var sanctions = states("s.type", SanctionType.values(), SANCTIONS, range, "s.executed_at", true);
        states("s.status", SanctionStatus.values(), SANCTIONS, range, "s.executed_at", true).forEach((status, n) -> {
            if (!status.equals("total")) sanctions.put("status_" + status, n);
        });
        result.put("sanctions", sanctions);
        var appeals = states("a.status", AppealStatus.values(), APPEALS, range, "a.created_at", true);
        appeals.put("reversed", count(APPEALS + " AND a.status='REVERSED'", range, "a.reviewed_at", true));
        result.put("appeals", appeals);
        var users = states("u.account_status", AccountStatus.values(), USERS, range, null, false);
        users.put("registered", count(USERS, range, "u.created_at", false));
        users.put("verified", count(USERS + " AND u.verification_status='VERIFIED'", range, null, false));
        result.put("users", users);
        return result;
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public String export(Range range, String actor) {
        var data = query(range, actor, true);
        db.update("INSERT INTO statistics_export_audit(actor_id,from_date,to_date,category_id) VALUES(:actor,:from,:to,:category)",
                range.parameters().addValue("actor", actor).addValue("from", range.from()).addValue("to", range.to()));
        var labels = Map.of("items", "商品", "orders", "订单", "users", "学生账号", "reports", "举报", "appeals", "申诉", "sanctions", "处置", "review", "本人商品审核");
        var csv = new StringBuilder("指标,数值\n");
        data.forEach((domain, metrics) -> metrics.forEach((key, n) -> csv.append(labels.get(domain)).append('-').append(key).append(',').append(n).append('\n')));
        return csv.toString();
    }
}
