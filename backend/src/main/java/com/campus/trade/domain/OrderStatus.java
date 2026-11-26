package com.campus.trade.domain;

/**
 * 订单状态：PENDING_SELLER_CONFIRM 待卖家确认 -> PENDING_HANDOVER 待交付 -> COMPLETED 已完成；
 * 卖家确认前买/卖任一方可取消，超时（24 小时）也会自动取消，均置为 CANCELLED。
 */
public enum OrderStatus
{
    PENDING_SELLER_CONFIRM, PENDING_HANDOVER, COMPLETED, CANCELLED
}