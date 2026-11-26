package com.campus.trade.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

/**
 * JWT 认证过滤器：每个请求读一次 Authorization: Bearer <token>，
 * 校验通过就把“用户 id + ROLE_角色”放进 SecurityContext，后续 @PreAuthorize 依赖它做判断。
 * token 缺失或非法都不抛错，交给后面的授权规则决定是否 401/403。
 */
@Component
public class JwtFilter extends OncePerRequestFilter
{
    private final JwtService jwt;
    public JwtFilter(JwtService jwt)
    {
        this.jwt = jwt;
    }

    /**
     * 解析请求头并填充认证信息；token 无效时静默忽略（保持匿名状态），最后总是放行给下一个过滤器。
     */
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException
    {
        String h = req.getHeader("Authorization");
        if (h != null && h.startsWith("Bearer "))
            try
            {
                Claims c = jwt.claims(h.substring(7));
                var auth = new UsernamePasswordAuthenticationToken(c.getSubject(), null, List.of(new SimpleGrantedAuthority("ROLE_" + c.get("role", String.class))));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
            catch (JwtException ignored)
            {
                
            }
        chain.doFilter(req, res);
    }
}