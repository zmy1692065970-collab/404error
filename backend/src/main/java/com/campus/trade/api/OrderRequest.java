package com.campus.trade.api;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

/**
 * 下单请求体：商品 id、约定交付时间（必填）、约定交付地点（可选）。
 */
public record OrderRequest(@NotBlank String itemId, @NotNull LocalDateTime agreedDeliveryTime, String agreedDeliveryPlace)
{
    
}