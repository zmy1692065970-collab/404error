package com.campus.trade.domain;

import jakarta.persistence.*;

import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "order_ticket")
@Getter
@Setter
@NoArgsConstructor
public class OrderTicket {
    @Id private String id = UUID.randomUUID().toString();
    private String itemId;
    @Transient private String itemTitle;
    @Transient private String itemCategoryId;
    @com.fasterxml.jackson.annotation.JsonIgnore private boolean deliveryReminderSent;
    @Transient private String buyerNickname;
    @Transient private String sellerNickname;
    @Transient private HandoverRecord handover;
    @com.fasterxml.jackson.annotation.JsonIgnore private String handoverCodeHash;
    @com.fasterxml.jackson.annotation.JsonIgnore private LocalDateTime handoverCodeExpiry;
    @com.fasterxml.jackson.annotation.JsonIgnore private int handoverCodeAttempts;

    public void invalidateHandoverCode() {
        handoverCodeHash = null;
        handoverCodeExpiry = null;
        handoverCodeAttempts = 0;
    }
    @Transient private boolean alreadyReviewed;
    @Transient private LocalDateTime reviewDeadline;
    @Transient private List<String> allowedActions;
    @Transient private List<TradeEvent> tradeEvents = new java.util.ArrayList<>();
    public record TradeEvent(long id, String action, String actorId, LocalDateTime recordedAt, String detail) {}

    @Transient private ReviewSummary myReview;
    @Transient private ReviewSummary counterpartyReview;

    public record ReviewSummary(
            int rating, String content, boolean anonymous, LocalDateTime createdAt) {
        public static ReviewSummary from(Review review) {
            return new ReviewSummary(
                    review.getRating(),
                    review.getContent(),
                    review.isAnonymous(),
                    review.getCreatedAt());
        }
    }

    @Column(length = 200)
    private String remark;

    private String buyerId;
    private String sellerId;
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;

    private LocalDateTime agreedDeliveryTime;
    private String agreedDeliveryPlace;
    @Embedded private Reschedule reschedule;

    @Embeddable @Getter @NoArgsConstructor @AllArgsConstructor
    public static class Reschedule {
        @Column(name = "proposal_id", length = 36) private String id;
        @Column(name = "proposal_requester", length = 64) private String requester;
        @Column(name = "proposed_time") private LocalDateTime time;
        @Column(name = "proposed_place") private String place;
    }

    @Enumerated(EnumType.STRING)
    private OrderStatus status = OrderStatus.PENDING_SELLER_CONFIRM;

    private boolean manualReview;
    private String terminationRequester;
    private String terminationReason;
    @Transient private boolean hasReturnRecord;
    @Transient private boolean hasHandoverEvidence;
    @Transient private boolean awaitingPhysicalReturn;
    @Transient private boolean itemFrozen;
    private boolean paidOffline;
    private String cancelReason;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime completedAt;
    private LocalDateTime cancelledAt;
}
