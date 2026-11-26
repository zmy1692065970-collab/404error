package com.campus.trade.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 订单维护任务：定期取消超时未确认的订单（FR-06-07）。
 */
@Component
public class OrderMaintenanceJob
{
    private final OrderService orders;
    public OrderMaintenanceJob(OrderService orders)
    {
        this.orders = orders;
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 60_000)
    public void cancelExpiredOrders()
    {
        orders.cancelExpired();
    }
}