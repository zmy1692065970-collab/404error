package com.campus.trade.api;

import jakarta.validation.constraints.*;

/**
 * 举报请求体：被举报用户 id 与被举报商品 id 至少填一个，另需举报类型与说明。
 */
public record ReportRequest(String reportedUserId, String reportedItemId, @NotBlank String reportType, @NotBlank String description)
{
    
}