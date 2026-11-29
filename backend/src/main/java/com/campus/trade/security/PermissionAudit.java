package com.campus.trade.security;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.HandlerMapping;

@Service
public class PermissionAudit {
    private final JdbcTemplate db;

    public PermissionAudit(JdbcTemplate db) {
        this.db = db;
    }

    /** 仅保存内部账号编号和路由模板，避免将学号、票据及表单内容写入日志。 */
    public void denied(HttpServletRequest request) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (route == null) {
            // 在安全过滤器中拒绝的请求尚未进入 MVC，仍记录已知的交易入口。
            String path = request.getServletPath();
            if (path.equals("/api/orders")
                    || path.equals("/api/reports")
                    || path.equals("/api/me/favorites")) route = path;
            else if (path.startsWith("/api/orders/")) route = "/api/orders/{id}/**";
            else if (path.startsWith("/api/items/") && path.endsWith("/favorite"))
                route = "/api/items/{id}/favorite";
        }
        db.update(
                "INSERT INTO permission_denial(actor_id, method, route) VALUES (?, ?, ?)",
                auth == null ? null : auth.getName(),
                request.getMethod(),
                route == null ? "unmapped" : route.toString());
    }
}
