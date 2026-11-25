package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 举报单：可举报商品（reportedItemId）或用户（reportedUserId），二者至少填一个（校验见 ReportController）。
 * 同一举报人对同一对象 24 小时内只能提交一次。
 */
@Entity
@Table(name = "report_ticket")
@Getter
@Setter
@NoArgsConstructor
public class ReportTicket
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 举报人用户 id */
    private String reporterId;
    /** 被举报用户 id（举报用户时填写） */
    private String reportedUserId;
    /** 被举报商品 id（举报商品时填写） */
    private String reportedItemId;
    /** 举报类型，如“虚假描述” */
    private String reportType;
    /** 举报说明，TEXT 字段 */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;
    /** 处理状态，初始待处理 */
    @Enumerated(EnumType.STRING)
    private ReportStatus status = ReportStatus.PENDING;
    /** 处理人（管理员）用户 id */
    private String reviewerId;
    /** 处理时间 */
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}