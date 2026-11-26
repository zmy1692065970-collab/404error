package com.campus.trade.config;

import java.util.Base64;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/** 连接数据库前检查凭据。异常只报告配置名称，避免将密钥写入日志。 */
public class SecretEnvironmentCheck implements EnvironmentPostProcessor, Ordered {
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        requireSecret(env, "app.jwt-secret", "APP_JWT_SECRET");
        requireSecret(env, "spring.datasource.password", "DB_PASSWORD");
        requireSecret(env, "minio.secret-key", "MINIO_SECRET_KEY");
        String key = requireSecret(env, "app.identity-key", "CAMPUS_IDENTITY_KEY");
        try {
            if (Base64.getDecoder().decode(key).length == 32) return;
        } catch (IllegalArgumentException ignored) {
            // 非法的 Base64 与长度不正确使用相同的错误提示。
        }
        throw new IllegalStateException("CAMPUS_IDENTITY_KEY must encode 32 random bytes as Base64");
    }

    private String requireSecret(ConfigurableEnvironment env, String property, String variable) {
        String value;
        try {
            value = env.getProperty(property, "").trim();
        } catch (IllegalArgumentException missing) {
            throw new IllegalStateException("Missing required configuration: " + variable);
        }
        if (value.length() < 32 || value.contains("change-in-production") || value.contains("change-me") || value.startsWith("${")) {
            throw new IllegalStateException(variable + " must contain a private secret of at least 32 characters");
        }
        return value;
    }
}
