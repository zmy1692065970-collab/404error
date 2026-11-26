package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record ReportRequest(
    String reportedUserId,
    String reportedItemId,
    @NotBlank String reportType,
    @NotBlank String description
) {}
