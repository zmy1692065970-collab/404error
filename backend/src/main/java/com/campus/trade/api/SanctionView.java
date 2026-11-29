package com.campus.trade.api;

import java.time.LocalDateTime;

/** 被处置人可见的处置记录：不暴露执行人账号，只给处置编号与依据。 */
public record SanctionView(
        String id,
        String reportId,
        String type,
        String typeLabel,
        int level,
        String basisItems,
        String reason,
        String status,
        String itemTitle,
        LocalDateTime executedAt,
        LocalDateTime endsAt) {}
