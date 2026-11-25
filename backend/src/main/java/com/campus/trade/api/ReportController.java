package com.campus.trade.api;

import com.campus.trade.domain.ReportTicket;
import com.campus.trade.repo.ReportRepository;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;

/**
 * 举报接口：举报商品或用户，要求二者至少提供一个，并限制 24 小时内不得重复举报同一对象。
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController
{
    private final ReportRepository reports;
    public ReportController(ReportRepository r)
    {
        reports = r;
    }

    /**
     * 提交举报：先用最近 24 小时是否已举报过同一对象做去重，再落库为待处理。
     */
    @PostMapping
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody ReportRequest r)
    {
        boolean hasItem = r.reportedItemId() != null && !r.reportedItemId().isBlank();
        boolean hasUser = r.reportedUserId() != null && !r.reportedUserId().isBlank();
        if (!hasItem && !hasUser)
            throw new IllegalArgumentException("report target is required");
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        boolean duplicate = hasItem ? reports.existsByReporterIdAndReportedItemIdAndCreatedAtAfter(a.getName(), r.reportedItemId(), since) : reports.existsByReporterIdAndReportedUserIdAndCreatedAtAfter(a.getName(), r.reportedUserId(), since);
        if (duplicate)
            throw new IllegalArgumentException("duplicate report within 24 hours");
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