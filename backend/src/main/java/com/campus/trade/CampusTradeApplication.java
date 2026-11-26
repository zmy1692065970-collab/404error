package com.campus.trade;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 校园二手交易平台启动类。@EnableScheduling 用于开启定时任务（订单超时自动取消，见 OrderMaintenanceJob）。
 */
@SpringBootApplication
@EnableScheduling
public class CampusTradeApplication
{
    /** 应用入口 */
    public static void main(String[] args)
    {
        SpringApplication.run(CampusTradeApplication.class, args);
    }
}