package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

/** SMRP-01 举报单。举报人身份只在内部核实界面出现，对外通知不得携带。 */
@Entity
@Table(name = "report_ticket")
@Getter
@Setter
@NoArgsConstructor
public class ReportTicket {

    @Id
    private String id = UUID.randomUUID().toString();

    private String reporterId;
    private String reportedUserId;
    private String reportedItemId;

    /** 举报提交时的商品名，保留审核时所指的商品。 */
    @Column(length = 40)
    private String reportedItemTitle;

    @Enumerated(EnumType.STRING)
    private ReportTarget targetType;

    @Column(length = 32)
    private String reportType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    private ReportStatus status = ReportStatus.PENDING;

    /** 历史字段：新流程在决定处置时写入本次操作的管理员。 */
    private String reviewerId;

    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt = LocalDateTime.now();

    /** 领取核实的人与时间（审核员或管理员）。 */
    private String claimedBy;

    private LocalDateTime claimedAt;

    private String resolvedBy;
    private LocalDateTime resolvedAt;

    /** DISMISSED / SANCTIONED。 */
    @Column(length = 32)
    private String resolution;

    @Column(length = 1000)
    private String resolutionReason;

    /** 无截止时间也可处于等待补证中。最近一次补证理由独立保留。 */
    @Column(nullable = false)
    private boolean evidenceRequested;

    /** 本次补证的截止时间，仅在配置期限时设置。 */
    private LocalDateTime evidenceDeadline;

    /** 最近一次补证要求，供举报人补交时对照。 */
    @Column(length = 300)
    private String evidenceRequestReason;

    /** 审核员的建议：DISMISS 或 SANCTION，须由管理员决定。 */
    @Column(length = 32)
    private String suggestion;

    private Integer suggestedLevel;

    @Column(length = 32)
    private String suggestedType;

    @Column(length = 500)
    private String suggestedBasis;

    @Column(length = 1000)
    private String suggestedReason;

    private String suggestedBy;
    private LocalDateTime suggestedAt;

    @Version private long version;
}
