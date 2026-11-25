package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * 认证业务：注册与登录。注册只允许创建学生账号；登录校验失败统一返回“凭证无效”，不区分学号不存在还是密码错误。
 */
@Service
public class AuthService
{
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt)
    {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    /** 注册：学号查重后落库，密码经 BCrypt 加密，角色固定为 STUDENT */
    @Transactional
    public UserAccount register(RegisterRequest r)
    {
        if (users.findByStudentId(r.studentId()).isPresent())
            throw new IllegalArgumentException("studentId already registered");
        return users.save(new UserAccount(r.studentId(), r.nickname(), r.realName(), r.college(), encoder.encode(r.password()), Role.STUDENT));
    }

    /** 登录：校验密码哈希，成功后返回 token 与用户基本信息（不含密码哈希） */
    public Map<String, Object> login(LoginRequest r)
    {
        UserAccount u = users.findByStudentId(r.studentId()).orElseThrow(() -> new IllegalArgumentException("invalid credentials"));
        if (!encoder.matches(r.password(), u.getPasswordHash()))
            throw new IllegalArgumentException("invalid credentials");
        return Map.of("token", jwt.token(u), "user", Map.of("id", u.getId(), "studentId", u.getStudentId(), "nickname", u.getNickname(), "role", u.getRole()));
    }
}