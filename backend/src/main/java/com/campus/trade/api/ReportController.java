package com.campus.trade.api;

import com.campus.trade.domain.ReportTicket;
import com.campus.trade.repo.ReportRepository;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportRepository reports;

    public ReportController(ReportRepository r) {
        reports = r;
    }

    @PostMapping
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody ReportRequest r) {
        boolean hasItem = r.reportedItemId() != null && !r.reportedItemId().isBlank();
        boolean hasUser = r.reportedUserId() != null && !r.reportedUserId().isBlank();
        if (!hasItem && !hasUser) {
            throw new IllegalArgumentException("report target is required");
        }

        // 按举报人和目标检查最近 24 小时的记录；同时给出两类目标时优先按商品去重。
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        boolean duplicate = hasItem
            ? reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(
                a.getName(),
                r.reportedItemId(),
                since
            )
            : reports.existsByReporterIdAndReportedUserIdAndCreatedAtAfter(
                a.getName(),
                r.reportedUserId(),
                since
            );
        if (duplicate) {
            throw new IllegalArgumentException("duplicate report within 24 hours");
        }

        ReportTicket x = new ReportTicket();
        x.setReporterId(a.getName());
        x.setReportedUserId(r.reportedUserId());
        x.setReportedItemId(r.reportedItemId());
        x.setReportType(r.reportType());
        x.setDescription(r.description());
        x.setCreatedAt(LocalDateTime.now());
        return ApiResponse.ok(reports.save(x));
    }
}
