package com.campus.trade.notify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查与部署自检接口（§15.3「健康检查区分应用存活与依赖可用；管理端点不公开敏感信息」）。
 *
 * <p>三个探针：</p>
 * <ul>
 *   <li>{@code GET /api/health/live}：进程存活（不查依赖，避免数据库抖动导致容器被反复重启）；</li>
 *   <li>{@code GET /api/health/ready}：依赖可用（这里检查数据库；数据库不可用时返回 <b>503</b>）；</li>
 *   <li>{@code GET /api/health/info}：应用名、版本、profile 与通知参数，作为部署验收的取证信息。</li>
 * </ul>
 *
 * <p>这三个路径在 SecurityConfig 中被放行（否证：容器/脚本探针不该需要业务 token），
 * 返回内容不含密钥、连接串、账号信息等敏感字段（Q-21、Q-22）。</p>
 */
@RestController
@RequestMapping("/api/health")
public class HealthController
{
    private final JdbcTemplate jdbc;

    @Value("${spring.application.name:campus-trade}")
    private String appName = "campus-trade";

    @Value("${spring.profiles.active:default}")
    private String profiles = "default";

    @Value("${campus.build.version:0.1.0}")
    private String version = "0.1.0";

    @Value("${campus.notify.relay-interval-ms:5000}")
    private long relayIntervalMs = 5000;

    @Value("${campus.notify.scan-interval-ms:15000}")
    private long scanIntervalMs = 15000;

    @Value("${campus.notify.backoff-minutes:1,5,30}")
    private String backoffMinutes = "1,5,30";

    public HealthController(JdbcTemplate jdbc)
    {
        this.jdbc = jdbc;
    }

    /** 存活探针：只要进程能响应即为 UP */
    @GetMapping("/live")
    public Map<String, Object> live()
    {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("app", appName);
        body.put("time", LocalDateTime.now().toString());
        return body;
    }

    /** 就绪探针：数据库不可用时返回 503，便于部署脚本判定“启动完成且可服务” */
    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> ready()
    {
        Map<String, Object> body = new LinkedHashMap<>();
        Map<String, String> checks = new LinkedHashMap<>();
        boolean databaseUp;
        try
        {
            Integer one = jdbc.queryForObject("select 1", Integer.class);
            databaseUp = one != null && one == 1;
            checks.put("database", databaseUp ? "UP" : "DOWN");
        }
        catch (RuntimeException ex)
        {
            databaseUp = false;
            checks.put("database", "DOWN");
            // 只暴露异常类型，不暴露连接串/账号（Q-21）
            checks.put("databaseError", ex.getClass().getSimpleName());
        }
        body.put("status", databaseUp ? "UP" : "DOWN");
        body.put("checks", checks);
        body.put("time", LocalDateTime.now().toString());
        return ResponseEntity.status(databaseUp ? 200 : 503).body(body);
    }

    /** 部署信息：供验收记录留证（版本、profile、通知任务参数） */
    @GetMapping("/info")
    public Map<String, Object> info()
    {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", appName);
        body.put("version", version);
        body.put("profiles", profiles);
        body.put("javaVersion", System.getProperty("java.version"));
        body.put("time", LocalDateTime.now().toString());
        Map<String, Object> notify = new LinkedHashMap<>();
        notify.put("channel", "IN_APP");
        notify.put("externalChannel", "未开通（Q-08：微信服务号/短信不启用）");
        notify.put("relayIntervalMs", relayIntervalMs);
        notify.put("scanIntervalMs", scanIntervalMs);
        notify.put("backoffMinutes", backoffMinutes);
        body.put("notification", notify);
        return body;
    }
}
