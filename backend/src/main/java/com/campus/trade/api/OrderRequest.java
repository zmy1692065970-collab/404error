package com.campus.trade.api;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public record OrderRequest(
        @NotBlank String itemId,
        LocalDateTime agreedDeliveryTime,
        @Size(max = 255) String agreedDeliveryPlace,
        @Size(max = 200) String remark,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        @DecimalMin("0.00") @Digits(integer=8, fraction=2) java.math.BigDecimal expectedPrice) {}
