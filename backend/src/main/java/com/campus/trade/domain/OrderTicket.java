package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 订单（order_ticket 表）。下单时把商品的价格、交付方式快照进来，
 * 之后即使商品被改价也不影响已成交订单。
 */
@Entity
@Table(name = "order_ticket")
@Getter
@Setter
@NoArgsConstructor
public class OrderTicket
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 商品 id */
    private String itemId;
    /** 买家用户 id */
    private String buyerId;
    /** 卖家用户 id（下单时从商品上带入） */
    private String sellerId;
    /** 成交价快照 */
    private BigDecimal price;
    /** 交付方式快照 */
    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;
    /** 约定交付时间（下单时买家填写） */
    private LocalDateTime agreedDeliveryTime;
    /** 约定交付地点 */
    private String agreedDeliveryPlace;
    /** 订单状态，初始等待卖家确认 */
    @Enumerated(EnumType.STRING)
    private OrderStatus status = OrderStatus.PENDING_SELLER_CONFIRM;
    /** 线下是否已收款（卖家勾选，系统不接在线支付） */
    private boolean paidOffline;
    /** 取消原因：买家取消 / 卖家拒绝 / 超时自动取消 */
    private String cancelReason;
    private LocalDateTime createdAt = LocalDateTime.now();
}