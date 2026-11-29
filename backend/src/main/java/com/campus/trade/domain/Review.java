package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "review",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_review_order_reviewer",
        columnNames = { "order_id", "reviewer_id" }
    )
)
@Getter
@Setter
@NoArgsConstructor
public class Review {

    @Id
    private String id = UUID.randomUUID().toString();

    private String orderId;
    private String reviewerId;
    private String revieweeId;
    private int rating;

    @Column(length = 500)
    private String content;

    private boolean anonymous;
    private LocalDateTime createdAt = LocalDateTime.now();
}
