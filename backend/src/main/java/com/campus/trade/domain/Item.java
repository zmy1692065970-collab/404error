package com.campus.trade.domain;

import jakarta.persistence.*;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "item")
@Getter
@Setter
@NoArgsConstructor
public class Item {

    @Id private String id = UUID.randomUUID().toString();

    @com.fasterxml.jackson.annotation.JsonIgnore private String returnHoldOrderId;

    @Column(nullable = false)
    private String sellerId;

    private String categoryId;

    @Transient private BigDecimal minimumOfferPrice;
    @Transient private String sellerNickname;
    @Transient private String sellerCollege;
    @Transient private long sellerCompletedTrades;
    @Transient private java.util.List<Long> sellerRatingDistribution = java.util.List.of(0L, 0L, 0L, 0L, 0L);
    @Transient private long sellerReviewCount;
    @Transient private Double sellerAverageRating;
    @Transient private LocalDateTime lastApprovedAt;

    @Column(length = 40)
    private String title;

    @Column(length = 1000)
    private String description;

    @Column(precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    private ItemCondition itemCondition;

    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;

    @Enumerated(EnumType.STRING)
    private ItemStatus status = ItemStatus.DRAFT;

    private String claimedBy;
    @com.fasterxml.jackson.annotation.JsonIgnore private String rejectedDigest;
    private String rejectReason;
    private int viewCount;
    private LocalDateTime publishedAt;
    private LocalDateTime listedAt;
    private LocalDateTime createdAt = LocalDateTime.now();

    // JPA 在更新时核对版本号，防止旧数据覆盖较新的商品状态。
    @Version private long version;
}
