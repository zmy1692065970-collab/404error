package com.campus.trade.api;

import jakarta.validation.constraints.*;

/**
 * 登录请求体：学号 + 密码。
 */
public record LoginRequest(@NotBlank String studentId, @NotBlank String password)
{
    
}