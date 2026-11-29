package com.campus.trade.notify;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 站内信（表 notification），架构 §8.2「支撑：notification、state_transition_log、statistics_metric —
 * 通知未读计数」、§13.1「站内信必做并持久化（落库、未读计数、已读状态）」。
 *
 * <p>为什么不是前端本地数据：Q-15 明确禁止“API 失败后本地伪造成功”，
 * FR-11-03 也要求未读数与已读状态可跨刷新保持，所以站内信必须落库并带未读计数。</p>
 */
@Entity
@Table(name = "notification",
        uniqueConstraints = @UniqueConstraint(name = "uk_notification_event_recipient",
                columnNames = {"event_id", "recipient_id", "template_code"}),
        indexes = {
                @Index(name = "idx_notification_recipient_created", columnList = "recipient_id,created_at"),
                @Index(name = "idx_notification_recipient_unread", columnList = "recipient_id,read_flag")
        })
@Getter
@Setter
@NoArgsConstructor
public class Notification
{
    @Id
    @Column(length = 36)
    private String id = UUID.randomUUID().toString();

    /** 来源事件 id（event_outbox.id）：同一事件重复投递时靠它做消费者幂等 */
    @Column(name = "event_id", nullable = false, length = 36)
    private String eventId;

    /** 接收人 user id */
    @Column(name = "recipient_id", nullable = false, length = 36)
    private String recipientId;

    /** 模板编码 = 事件类型，如 ORDER_CREATED */
    @Column(name = "template_code", nullable = false, length = 60)
    private String templateCode;

    /** 关联的 V2.5 状态转换编号（可空） */
    @Column(name = "transition_code", length = 20)
    private String transitionCode;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false, length = 1000)
    private String content;

    /** 关联业务对象类型，如 ORDER / ITEM，界面点击可跳转 */
    @Column(name = "ref_type", nullable = false, length = 30)
    private String refType;

    @Column(name = "ref_id", nullable = false, length = 64)
    private String refId;

    /** 通道编码；当前只开通站内信（Q-08） */
    @Column(nullable = false, length = 20)
    private String channel = "IN_APP";

    /** 是否已读（列名避开 SQL 关键字 read） */
    @Column(name = "read_flag", nullable = false)
    private boolean readFlag;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
