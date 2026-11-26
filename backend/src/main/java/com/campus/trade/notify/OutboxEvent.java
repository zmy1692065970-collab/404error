package com.campus.trade.notify;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 通知事件发件箱（表 event_outbox），架构 §8.3「event_outbox：保存待投递事件与通道任务」。
 *
 * <p>设计要点（ADR-07）：</p>
 * <ul>
 *   <li><b>一条事件只对应一个接收人</b>：需要通知买卖双方时写入两条事件，
 *       这样去重键、退避次数、人工补发都可以按人精确控制，避免“一条事件部分成功”的中间态。</li>
 *   <li><b>去重键 dedupeKey 唯一</b>：同一业务事实（如同一笔订单下单成功）重复采集时，
 *       第二次写库会被唯一约束或预检查挡下，因此“事件重复投递、消费者重复处理”都不会重复产生站内信（QA-11）。</li>
 *   <li><b>投递与业务事务分离</b>：业务提交后由 {@link OutboxRelayJob} 异步投递，
 *       投递失败（通道故障）只让事件进入 RETRYING，不会回滚已提交的订单/商品数据（TR-02）。</li>
 * </ul>
 */
@Entity
@Table(name = "event_outbox",
        uniqueConstraints = @UniqueConstraint(name = "uk_event_outbox_dedupe", columnNames = "dedupe_key"),
        indexes = {
                @Index(name = "idx_event_outbox_due", columnList = "status,next_attempt_at"),
                @Index(name = "idx_event_outbox_created", columnList = "created_at")
        })
@Getter
@Setter
@NoArgsConstructor
public class OutboxEvent
{
    @Id
    @Column(length = 36)
    private String id = UUID.randomUUID().toString();

    /** 去重键：事件类型 + 业务对象 + 接收人（+ 状态指纹），全表唯一 */
    @Column(name = "dedupe_key", nullable = false, length = 200)
    private String dedupeKey;

    /** 事件类型（也是站内信模板编码），如 ORDER_CREATED、ITEM_AUDIT_REJECTED */
    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;

    /** 关联的 V2.5 状态转换编号，如 SMO-01-ST-14；非状态转换的通知（如交付登记）为 null */
    @Column(name = "transition_code", length = 20)
    private String transitionCode;

    /** 业务对象类型：ORDER / ITEM / ACCOUNT / REPORT */
    @Column(name = "aggregate_type", nullable = false, length = 30)
    private String aggregateType;

    /** 业务对象 id（订单 id / 商品 id 等） */
    @Column(name = "aggregate_id", nullable = false, length = 64)
    private String aggregateId;

    /** 接收人用户 id（UserAccount.id） */
    @Column(name = "recipient_id", nullable = false, length = 36)
    private String recipientId;

    /** 站内信标题（服务端生成，不接受前端传入，避免越权向他人推送任意内容） */
    @Column(nullable = false, length = 120)
    private String title;

    /** 站内信正文（已按隐私要求裁剪，不含学号/联系方式/举报人身份） */
    @Column(nullable = false, length = 1000)
    private String content;

    /** 事件负载摘要（排查用，不含隐私字段） */
    @Column(length = 2000)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxStatus status = OutboxStatus.PENDING;

    /** 已失败次数（成功投递前一直累加，上限 3，超过转 DEAD） */
    @Column(nullable = false)
    private int attempts;

    /** 下一次允许投递的时间：初次为写入时间，失败后按 1/5/30 分钟退避 */
    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt = LocalDateTime.now();

    /** 最近一次失败原因（截断到 500 字符，不含堆栈与内部类名，便于界面展示） */
    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;
}
