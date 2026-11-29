package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "handover_record",
    uniqueConstraints = @UniqueConstraint(name = "uk_handover_order", columnNames = "order_id")
)
@Getter
@Setter
@NoArgsConstructor
public class HandoverRecord {

    @Id
    private String id = UUID.randomUUID().toString();

    private String orderId;
    private LocalDateTime actualDeliveryTime;
    private String deliveryPlace;

    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;

    private boolean sellerRecorded;
    private boolean buyerConfirmed;

    public HandoverRecord(String orderId, LocalDateTime time, String place, DeliveryMethod method) {
        this.orderId = orderId;
        this.actualDeliveryTime = time;
        this.deliveryPlace = place;
        this.deliveryMethod = method;
        this.sellerRecorded = true;
    }
}
