package com.campus.trade.api;

/**
 * 审核请求体：approved=是否通过；rejectReason=驳回理由（不通过时填写）。
 */
public record AuditRequest(boolean approved, String rejectReason)
{
}