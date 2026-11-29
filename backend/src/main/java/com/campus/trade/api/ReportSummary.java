package com.campus.trade.api;

import java.time.LocalDateTime;

/** 用户侧举报摘要：不包含审核员建议、举报人身份等内部字段。 */
public record ReportSummary(
        String id,
        String targetType,
        String targetId,
        String reportType,
        String reportTypeLabel,
        String status,
        String statusLabel,
        String description,
        String resolutionReason,
        LocalDateTime evidenceDeadline,
        boolean canSupplement,
        String evidenceRequestReason,
        LocalDateTime createdAt,
        LocalDateTime resolvedAt) {}
