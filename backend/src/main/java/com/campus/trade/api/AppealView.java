package com.campus.trade.api;

import java.time.LocalDateTime;

/** 本人申诉记录。 */
public record AppealView(
        String id,
        String reportId,
        String status,
        String statusLabel,
        String reason,
        String decisionReason,
        LocalDateTime createdAt,
        LocalDateTime reviewedAt) {}
