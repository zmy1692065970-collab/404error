package com.campus.trade.security;

import com.campus.trade.domain.*;
import com.campus.trade.repo.UserRepository;

import io.jsonwebtoken.JwtException;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;

@Component
public class JwtFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;

    public JwtFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                String id = jwt.claims(header.substring(7)).getSubject();
                users.findAccessById(id).ifPresent(access -> authenticate(id, access));
            } catch (JwtException | IllegalArgumentException invalidToken) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }

    /** 认证通过、限权和角色变更后，已有令牌从下一次请求起应用新权限。 */
    private void authenticate(String id, UserRepository.Access access) {
        var authorities = new ArrayList<SimpleGrantedAuthority>();
        boolean active = access.getAccountStatus() == AccountStatus.ACTIVE;
        if (active) authorities.add(new SimpleGrantedAuthority("ROLE_" + access.getRole()));
        if (access.getRole() == Role.STUDENT
                && access.getVerificationStatus() == VerificationStatus.VERIFIED) {
            if (active) authorities.add(new SimpleGrantedAuthority("TRADE_CREATE"));
            if (active || access.getAccountStatus() == AccountStatus.RESTRICTED) {
                authorities.add(new SimpleGrantedAuthority("TRADE_HISTORY"));
            }
        }
        var authentication = new UsernamePasswordAuthenticationToken(id, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
