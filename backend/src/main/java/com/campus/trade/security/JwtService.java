package com.campus.trade.security;

import com.campus.trade.domain.UserAccount;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expiration;

    public JwtService(
        @Value("${app.jwt-secret}") String secret,
        @Value("${app.jwt-expiration-minutes:120}") long minutes
    ) {
        key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        expiration = minutes * 60_000;
    }

    public String token(UserAccount u) {
        return Jwts.builder()
            .subject(u.getId())
            .claim("studentId", u.getStudentId())
            .claim("role", u.getRole().name())
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + expiration))
            .signWith(key)
            .compact();
    }

    public Claims claims(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}
