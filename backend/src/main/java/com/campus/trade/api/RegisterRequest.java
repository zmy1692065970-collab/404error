package com.campus.trade.api;

import jakarta.validation.constraints.*;

/**
 * 注册请求体：学号、昵称、真实姓名、学院、密码（8~72 位）。
 */
public record RegisterRequest(@NotBlank String studentId, @NotBlank @Size(min = 2, max = 16) String nickname, @NotBlank String realName, @NotBlank String college, @NotBlank @Size(min = 8, max = 72) String password)
{
    
}