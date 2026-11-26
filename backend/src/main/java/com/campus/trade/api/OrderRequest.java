package com.campus.trade.api;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public record OrderRequest(
        @NotBlank String itemId,
        LocalDateTime agreedDeliveryTime,
        @Size(max = 255) String agreedDeliveryPlace,
        @Size(max = 200) String remark) {}
