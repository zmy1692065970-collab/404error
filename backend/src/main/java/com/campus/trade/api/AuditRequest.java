package com.campus.trade.api;

public record AuditRequest(boolean approved, String rejectReason, Long expectedVersion) {}
