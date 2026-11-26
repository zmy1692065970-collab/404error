package com.campus.trade.api;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

public record HandoverRequest(
    @NotNull LocalDateTime actualDeliveryTime,
    @NotBlank String deliveryPlace
) {}
