package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record ReviewRequest(
    @NotBlank String revieweeId,
    @Min(1) @Max(5) int rating,
    String content,
    boolean anonymous
) {}
