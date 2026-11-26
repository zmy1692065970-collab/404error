package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record RegisterRequest(
        @NotBlank @Pattern(regexp = "[0-9]{8,12}", message = "学号须为 8～12 位数字") String studentId,
        @NotBlank @Size(min = 2, max = 16) String nickname,
        @NotBlank @Size(max = 64) String realName,
        @NotBlank @Size(max = 80) String college,
        @NotBlank @Size(min = 8, max = 72, message = "注册密码长度须为 8～72 个字符") String password) {}
