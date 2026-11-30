package com.campus.trade.api;

import com.campus.trade.identity.VerificationService;
import com.campus.trade.service.AuthService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService service;
    private final VerificationService verification;

    public AuthController(AuthService service, VerificationService verification) {
        this.service = service;
        this.verification = verification;
    }

    record Ticket(@NotBlank @Size(max = 4096) String ticket) {}

    record Mailbox(@NotBlank @Email @Size(max = 180) String email) {}

    record Fallback(@NotBlank @Email @Size(max = 180) String email,
                    @NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}

    record Decision(@NotNull Boolean approved) {}

    private String actor(Authentication auth) {
        if (auth == null) throw BusinessError.auth("请先登录");
        return auth.getName();
    }

    @PostMapping("/register")
    public ApiResponse<?> register(@Valid @RequestBody RegisterRequest r) {
        var u = service.register(r);
        return ApiResponse.ok(Map.of("id", u.getId(), "accountStatus", u.getAccountStatus()));
    }

    @PostMapping("/login")
    public ApiResponse<?> login(@Valid @RequestBody LoginRequest r) {
        return ApiResponse.ok(service.login(r));
    }

    @GetMapping("/me")
    public ApiResponse<?> me(Authentication a) {
        return ApiResponse.ok(service.profile(actor(a)));
    }

    @PatchMapping("/me")
    public ApiResponse<?> edit(Authentication a, @Valid @RequestBody ProfilePatch p) {
        return ApiResponse.ok(service.edit(actor(a), p));
    }

    @GetMapping("/applications")
    public ApiResponse<?> status(Authentication a) {
        return ApiResponse.ok(verification.status(actor(a)));
    }

    @PostMapping("/applications")
    public ApiResponse<?> submit(Authentication a, @Valid @RequestBody Ticket t) {
        var result = verification.submit(actor(a), t.ticket());
        if ("UNAVAILABLE".equals(result.stage()))
            throw BusinessError.external("校园认证服务不可用，申请保留在审核中");
        if ("INVALID".equals(result.stage()) || "REJECTED".equals(result.stage()))
            throw BusinessError.auth("票据或在校身份材料不匹配");
        return ApiResponse.ok(result);
    }

    @PostMapping("/applications/{id}/fallback/code")
    public ApiResponse<?> sendCode(Authentication a, @PathVariable String id, @Valid @RequestBody Mailbox m) {
        return ApiResponse.ok(verification.sendCode(actor(a), id, m.email()));
    }

    @PostMapping("/applications/{id}/fallback")
    public ApiResponse<?> fallback(
            Authentication a, @PathVariable String id, @Valid @RequestBody Fallback f) {
        return ApiResponse.ok(verification.fallback(actor(a), id, f.email(), f.code()));
    }

    @GetMapping("/applications/pending")
    public ApiResponse<?> pending(Authentication a) {
        return ApiResponse.ok(verification.pending(actor(a)));
    }

    @PostMapping("/applications/{id}/review")
    public ApiResponse<?> review(
            Authentication a, @PathVariable String id, @Valid @RequestBody Decision d) {
        return ApiResponse.ok(verification.review(actor(a), id, d.approved()));
    }
}
