package com.campus.trade.api;

import jakarta.validation.constraints.NotBlank;

public record RejectRequest(@NotBlank String reason) {}
