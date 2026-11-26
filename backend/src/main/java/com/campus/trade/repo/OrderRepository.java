package com.campus.trade.repo;

import com.campus.trade.domain.OrderStatus;
import com.campus.trade.domain.OrderTicket;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

/** 订单数据访问。 */
public interface OrderRepository extends JpaRepository<OrderTicket, String>
{
    /** 查某人买过的或卖出的全部订单，按创建时间倒序 */
    List<OrderTicket> findByBuyerIdOrSellerIdOrderByCreatedAtDesc(String buyer, String seller);
    /** 查某状态且创建时间早于给定时刻的订单（定时任务用它找超时未确认的单） */
    List<OrderTicket> findByStatusAndCreatedAtBefore(OrderStatus status, LocalDateTime createdAt);
}