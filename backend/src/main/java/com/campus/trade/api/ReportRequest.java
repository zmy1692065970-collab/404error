package com.campus.trade.api;

import java.util.List;

/** FR-09-01：举报对象、类型、事实描述与证据截图均必填。 */
public record ReportRequest(
        String targetType, String targetId, String reportType, String description,
        List<String> evidence) {}
