package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record ReviewRequest(
        String revieweeId,
        @Min(1) @Max(5) int rating,
        @Size(max = 500) String content,
        boolean anonymous) {}
