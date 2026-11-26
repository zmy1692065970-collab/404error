package com.campus.trade.api;

import java.util.List;

/** 举报人在补充期限内重新提交的证据编号（先经 /api/reports/evidence 上传）。 */
public record EvidenceSupplementRequest(List<String> evidence) {}
