package com.campus.trade.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "order_ticket")
@Getter
@Setter
@NoArgsConstructor
public class OrderTicket {

    @Id
    private String id = UUID.randomUUID().toString();

    private String itemId;

    // 标题供订单列表展示，读取时由商品表补齐。
    @Transient
    private String itemTitle;

    private String buyerId;
    private String sellerId;
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;

    private LocalDateTime agreedDeliveryTime;
    private String agreedDeliveryPlace;

    @Enumerated(EnumType.STRING)
    private OrderStatus status = OrderStatus.PENDING_SELLER_CONFIRM;

    private boolean paidOffline;
    private String cancelReason;
    private LocalDateTime createdAt = LocalDateTime.now();
}
