package com.campus.trade.api;

import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record AcceptOrderRequest(
        LocalDateTime agreedDeliveryTime, @Size(max = 255) String agreedDeliveryPlace) {}
