package com.campus.trade.security;

import com.campus.trade.domain.UserAccount;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * JWT 签发与解析：HS256 对称密钥（app.jwt-secret），默认有效期 120 分钟（app.jwt-expiration-minutes）。
 * token 的 subject 是用户 id，另带 studentId 与 role 两个 claim。
 */
@Service
public class JwtService
{
    private final SecretKey key;
    private final long expiration;
    /** 由配置注入密钥与有效期；密钥长度必须满足 HMAC-SHA256 的最短要求，否则启动即失败。 */
    public JwtService(@Value("${app.jwt-secret}") String secret, @Value("${app.jwt-expiration-minutes:120}") long minutes)
    {
        key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        expiration = minutes * 60_000;
    }

    /** 为用户签发 JWT：subject=用户 id，附带学号与角色，设置签发/过期时间 */
    public String token(UserAccount u)
    {
        return Jwts.builder().subject(u.getId()).claim("studentId", u.getStudentId()).claim("role", u.getRole().name()).issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + expiration)).signWith(key).compact();
    }

    /** 验签并解析 token；签名错误或已过期会抛 JwtException（由 JwtFilter 捕获后忽略） */
    public Claims claims(String token)
    {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}