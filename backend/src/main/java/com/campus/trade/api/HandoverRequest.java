package com.campus.trade.api;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

/**
 * 交付登记请求体：actualDeliveryTime=实际交付时间；deliveryPlace=实际交付地点。
 */
public record HandoverRequest(@NotNull LocalDateTime actualDeliveryTime, @NotBlank String deliveryPlace)
{
    
}