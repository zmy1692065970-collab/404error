package com.campus.trade.api;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

public record OrderRequest(
    @NotBlank String itemId,
    @NotNull LocalDateTime agreedDeliveryTime,
    String agreedDeliveryPlace
) {}
