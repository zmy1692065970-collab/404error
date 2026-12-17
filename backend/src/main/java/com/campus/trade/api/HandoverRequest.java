package com.campus.trade.api;

import com.campus.trade.domain.DeliveryMethod;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.List;

public record HandoverRequest(
        @NotNull LocalDateTime actualDeliveryTime,
        @NotBlank @Size(max = 255) String deliveryPlace,
        DeliveryMethod deliveryMethod,
        @NotNull @Size(min = 1, max = 3) List<@NotBlank String> evidenceIds,
        @Size(max = 8) String confirmationCode) {
    public HandoverRequest(LocalDateTime actualDeliveryTime, String deliveryPlace) {
        this(actualDeliveryTime, deliveryPlace, null, List.of(), null);
    }
}
