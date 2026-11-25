package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 互评记录：订单完成后买卖双方各可评价对方一次，同一订单同一个人只能评一次（见 OrderService.review）。
 */
@Entity
@Table(name = "review", uniqueConstraints = @UniqueConstraint(name = "uk_review_order_reviewer", columnNames = {"order_id", "reviewer_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Review
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 关联订单 id */
    private String orderId;
    /** 评价人用户 id */
    private String reviewerId;
    /** 被评价人用户 id（必须是交易对手方） */
    private String revieweeId;
    /** 评分 1~5 */
    private int rating;
    /** 评价内容，最长 500 字 */
    @Column(length = 500)
    private String content;
    /** 是否匿名展示 */
    private boolean anonymous;
    private LocalDateTime createdAt = LocalDateTime.now();
}