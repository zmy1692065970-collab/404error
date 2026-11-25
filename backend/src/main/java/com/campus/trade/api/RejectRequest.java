package com.campus.trade.api;

import jakarta.validation.constraints.NotBlank;

/**
 * 卖家拒绝订单的请求体：reason 为必填的拒绝理由。
 */
public record RejectRequest(@NotBlank String reason)
{
    
}