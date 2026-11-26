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
 * 放行 /api/auth/**（注册登录）、/h2-console/**（控制台）、/api/health/**（存活/就绪探针，S5 部署自检用）
 * 以及商品/分类的 GET 查询；其余接口一律需要认证。
 * JwtFilter 会在用户名密码过滤器之前解析 token 并填充 SecurityContext。
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig
{
    /** 密码编码器：BCrypt，注册时加密、登录时比对 */
    @Bean
    PasswordEncoder passwordEncoder()
    {
        return new BCryptPasswordEncoder();
    }

    /**
     * 过滤链：关闭 CSRF（纯 token 接口）、不建会话、按规则授权，并挂上 JWT 过滤器。
     * 同时关闭 X-Frame-Options，否则 H2 控制台无法内嵌显示。
     */
    @Bean
    SecurityFilterChain filter(HttpSecurity http, JwtFilter jwt) throws Exception
    {
        // S5 只改这一处：把部署自检探针 /api/health/** 加入放行名单，其余规则原样保留
        return http.csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).authorizeHttpRequests(a -> a.requestMatchers("/api/auth/**", "/h2-console/**", "/api/health/**").permitAll().requestMatchers(HttpMethod.GET, "/api/items/**", "/api/categories").permitAll().anyRequest().authenticated()).headers(h -> h.frameOptions(f -> f.disable())).addFilterBefore(jwt, UsernamePasswordAuthenticationFilter.class).build();
    }
}