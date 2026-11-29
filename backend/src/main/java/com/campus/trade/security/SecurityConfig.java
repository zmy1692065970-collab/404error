package com.campus.trade.security;

import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * 安全配置：无状态 JWT 鉴权。
 *
 * <p>S5 只在此处放行部署自检探针 <code>/api/health/**</code>（存活/就绪/部署信息），
 * 其余规则保持原有权限矩阵不变：公开集市查询与认证入口放行，写操作要求对应功能权限。</p>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 公开集市查询与认证入口；其余接口要求身份认证，审核权限由方法注解继续检查。 */
    @Bean
    SecurityFilterChain filter(
            HttpSecurity http,
            JwtFilter jwt,
            PermissionAudit audit,
            com.fasterxml.jackson.databind.ObjectMapper mapper)
            throws Exception {
        return http.csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                                (request, response, exception) -> {
                                                    response.setStatus(401);
                                                    response.setContentType(
                                                            "application/json;charset=UTF-8");
                                                    mapper.writeValue(
                                                            response.getOutputStream(),
                                                            new com.campus.trade.api.ApiErrors
                                                                    .Failure("AUTH_FAIL", "请重新登录"));
                                                })
                                        .accessDeniedHandler(
                                                (request, response, exception) -> {
                                                    audit.denied(request);
                                                    response.setStatus(403);
                                                    response.setContentType(
                                                            "application/json;charset=UTF-8");
                                                    mapper.writeValue(
                                                            response.getOutputStream(),
                                                            new com.campus.trade.api.ApiErrors
                                                                    .Failure(
                                                                    "PERM_DENIED", "当前账号没有操作权限"));
                                                }))
                .authorizeHttpRequests(
                        a ->
                                a.requestMatchers(
                                                HttpMethod.POST,
                                                "/api/auth/login",
                                                "/api/auth/register")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/items/**",
                                                "/api/categories",
                                                // S5：部署自检探针免登录（容器/脚本判断存活与依赖可用）
                                                "/api/health/**",
                                                "/",
                                                "/index.html",
                                                "/assets/**",
                                                "/favicon.ico",
                                                "/error")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/orders",
                                                "/api/items/*/favorite",
                                                "/api/reports",
                                                "/api/reports/evidence",
                                                "/api/reports/*/evidence")
                                        .hasAuthority("TRADE_CREATE")
                                        .requestMatchers(HttpMethod.GET, "/api/orders/*/evidence")
                                        .hasAnyAuthority("TRADE_HISTORY", "ROLE_ADMIN", "ROLE_AUDITOR")
                                        .requestMatchers(
                                                "/api/orders/**",
                                                "/api/me/favorites",
                                                "/api/items/*/favorite")
                                        .hasAuthority("TRADE_HISTORY")
                                        .anyRequest()
                                        .authenticated())
                .headers(h -> h.frameOptions(f -> f.disable()))
                .addFilterBefore(jwt, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
