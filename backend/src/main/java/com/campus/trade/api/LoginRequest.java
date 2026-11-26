package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record LoginRequest(@NotBlank String studentId, @NotBlank String password) {}
