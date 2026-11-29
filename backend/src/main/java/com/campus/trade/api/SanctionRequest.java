package com.campus.trade.api;

import java.time.LocalDateTime;

/** 管理员驳回举报或执行处置。封禁必须二次确认，处置必须填写依据条目。 */
public record SanctionRequest(
        String type,
        String basisItems,
        String reason,
        LocalDateTime endsAt,
        Boolean confirm) {}
