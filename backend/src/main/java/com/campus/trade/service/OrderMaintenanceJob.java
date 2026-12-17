package com.campus.trade.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class OrderMaintenanceJob {
    private final OrderService orders;

    public OrderMaintenanceJob(OrderService orders) {
        this.orders = orders;
    }

    @Scheduled(
            fixedDelayString = "${order.sweep-interval-minutes:10}",
            initialDelay = 1,
            timeUnit = TimeUnit.MINUTES)
    public void cancelExpiredOrders() {
        orders.cancelExpired();
    }

    @Scheduled(fixedDelay = 60, initialDelay = 5, timeUnit = TimeUnit.SECONDS)
    public void remindUpcomingHandovers() {
        orders.remindUpcomingHandovers(java.time.LocalDateTime.now());
    }
}
