package com.campus.trade.service;

import static com.campus.trade.api.BusinessError.*;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.identity.PrivateFields;
import com.campus.trade.repo.UserRepository;
import com.campus.trade.security.JwtService;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final PrivateFields fields;

    public AuthService(
            UserRepository users, PasswordEncoder encoder, JwtService jwt, PrivateFields fields) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.fields = fields;
    }

    @Transactional
    public UserAccount register(RegisterRequest r) {
        if (r.nickname().strip().length() < 2) throw input("昵称至少两个字符");
        if (users.findByStudentIndex(fields.index(r.studentId())).isPresent())
            throw conflict("该学号已注册");
        if (r.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw input("密码最多 72 个 UTF-8 字节");
        try {
            return users.saveAndFlush(
                    new UserAccount(
                            r.studentId(),
                            r.nickname().strip(),
                            r.realName().strip(),
                            r.college().strip(),
                            encoder.encode(r.password()),
                            Role.STUDENT));
        } catch (DataIntegrityViolationException e) {
            throw conflict("账号资料冲突");
        }
    }

    public Map<String, Object> profile(String id) {
        return profile(users.findById(id).orElseThrow());
    }

    // 本人资料白名单。商品列表及分享接口不得复用此 DTO。
    private Map<String, Object> profile(UserAccount u) {
        var values = new LinkedHashMap<String, Object>();
        values.put("id", u.getId());
        values.put("studentId", u.getStudentId());
        values.put("nickname", u.getNickname());
        values.put("role", u.getRole());
        values.put("college", u.getCollege());
        values.put("realName", u.getRealName());
        values.put("email", u.getEmail());
        values.put("phone", u.getPhone());
        values.put("accountStatus", u.getAccountStatus());
        values.put("usualDeliveryPlace", u.getUsualDeliveryPlace());
        values.put("verificationStatus", u.getVerificationStatus());
        values.put("verificationSource", u.getVerificationSource());
        return values;
    }

    @Transactional
    public Map<String, Object> edit(String id, ProfilePatch patch) {
        var u = users.lockAccount(id).orElseThrow();
        if (u.getAccountStatus() != AccountStatus.ACTIVE
                || u.getVerificationStatus() != VerificationStatus.VERIFIED)
            throw forbidden("通过认证且状态正常的账号可修改资料");
        if (patch.nickname() != null) {
            if (patch.nickname().strip().length() < 2) throw input("昵称至少两个字符");
            u.setNickname(patch.nickname().strip());
        }
        if (patch.email() != null) u.setEmail(patch.email().strip());
        if (patch.phone() != null) u.setPhone(patch.phone().strip());
        if (patch.usualDeliveryPlace() != null)
            u.setUsualDeliveryPlace(patch.usualDeliveryPlace().strip());
        return profile(u);
    }

    public Map<String, Object> login(LoginRequest r) {
        var u =
                users.findByStudentIndex(fields.index(r.studentId()))
                        .orElseThrow(() -> auth("学号或密码错误"));
        if (!encoder.matches(r.password(), u.getPasswordHash())) throw auth("学号或密码错误");
        if (u.getAccountStatus() == AccountStatus.BANNED) throw forbidden("账号已封禁");
        return Map.of("token", jwt.token(u), "user", profile(u));
    }
}
