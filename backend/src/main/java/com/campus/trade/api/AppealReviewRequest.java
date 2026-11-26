package com.campus.trade.api;

/** 管理员申诉复核：维持或改判；解除封禁需二次确认。 */
public record AppealReviewRequest(Boolean upheld, String reason, Boolean confirm) {}
