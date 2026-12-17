package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "favorite",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_user_item",
        columnNames = { "user_id", "item_id" }
    )
)
@Getter
@Setter
@NoArgsConstructor
public class Favorite {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(name = "user_id")
    private String userId;

    @Column(name = "item_id")
    private String itemId;

    private LocalDateTime createdAt = LocalDateTime.now();
    private java.math.BigDecimal watchedPrice;

    public Favorite(String userId, String itemId) {
        this.userId = userId;
        this.itemId = itemId;
    }
}
