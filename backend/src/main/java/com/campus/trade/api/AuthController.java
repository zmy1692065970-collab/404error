package com.campus.trade.api;

import com.campus.trade.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/**
 * 认证接口：注册与登录。这两个接口在 SecurityConfig 中被放行，无需 token。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController
{
    private final AuthService service;
    public AuthController(AuthService service)
    {
        this.service = service;
    }

    /** 学生注册：学号不可重复，新账号角色固定为 STUDENT；返回 id 与学号 */
    @PostMapping("/register")
    public ApiResponse<?> register(@Valid @RequestBody RegisterRequest r)
    {
        var u = service.register(r);
        return ApiResponse.ok(Map.of("id", u.getId(), "studentId", u.getStudentId()));
    }

    /** 登录：校验学号+密码，返回 { token, user }（token 为 JWT，前端存 localStorage） */
    @PostMapping("/login")
    public ApiResponse<?> login(@Valid @RequestBody LoginRequest r)
    {
        return ApiResponse.ok(service.login(r));
    }
}