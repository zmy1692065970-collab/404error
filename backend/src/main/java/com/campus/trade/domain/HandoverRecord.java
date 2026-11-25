package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 交付凭证：卖家登记实际交付时间/地点后生成，买家确认则 buyerConfirmed=true。
 * 订单完成（COMPLETED）的前提是这条记录存在（见 OrderService.complete）。
 */
@Entity
@Table(name = "handover_record", uniqueConstraints = @UniqueConstraint(name = "uk_handover_order", columnNames = "order_id"))
@Getter
@Setter
@NoArgsConstructor
public class HandoverRecord
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 关联订单 id */
    private String orderId;
    /** 实际交付时间（卖家填写） */
    private LocalDateTime actualDeliveryTime;
    /** 实际交付地点 */
    private String deliveryPlace;
    /** 交付方式，下单时从商品上带入 */
    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;
    /** 卖家是否已登记交付（生成记录即为 true） */
    private boolean sellerRecorded;
    /** 买家是否已确认收货 */
    private boolean buyerConfirmed;
    public HandoverRecord(String orderId, LocalDateTime time, String place, DeliveryMethod method)
    {
        this.orderId = orderId;
        this.actualDeliveryTime = time;
        this.deliveryPlace = place;
        this.deliveryMethod = method;
        this.sellerRecorded = true;
    }
}