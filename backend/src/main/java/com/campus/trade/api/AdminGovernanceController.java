package com.campus.trade.api;

import com.campus.trade.service.ReportService;
import com.campus.trade.service.OrderRequests;
import com.campus.trade.service.PlatformStatistics;
import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * 治理工作台：审核员领取核实并提建议，管理员决定处置与复核申诉。
 * 举报人身份只在本接口内部可见；证据查看逐次留痕，不提供导出。
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
public class AdminGovernanceController {
    private final ReportService reports;
    private final OrderRequests requests;
    private final PlatformStatistics statistics;

    public AdminGovernanceController(OrderRequests requests, ReportService reports, PlatformStatistics statistics) {
        this.reports = reports;
        this.requests = requests;
        this.statistics = statistics;
    }

    @GetMapping("/reports")
    public ApiResponse<?> reports(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String reporterId,
            @RequestParam(required = false) String reportedUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    LocalDateTime to) {
        return ApiResponse.ok(
                reports.search(status, targetType, reporterId, reportedUserId, from, to));
    }

    @GetMapping("/reports/{id}")
    public ApiResponse<?> detail(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(reports.staffDetail(id, actor.getName()));
    }

    @GetMapping("/reports/{id}/evidence")
    public ApiResponse<?> evidence(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(reports.evidenceLinks(id, actor.getName()));
    }

    @PostMapping("/reports/{id}/claim")
    public ApiResponse<?> claim(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(reports.claim(id, actor.getName()));
    }

    public record EvidenceRequest(String reason) {}

    @PostMapping("/reports/{id}/request-evidence")
    @PreAuthorize("hasRole('AUDITOR')")
    public ApiResponse<?> requestEvidence(
            Authentication actor, @PathVariable String id, @RequestBody EvidenceRequest request) {
        return ApiResponse.ok(reports.requestEvidence(id, actor.getName(), request.reason()));
    }

    @PostMapping("/reports/{id}/suggestion")
    @PreAuthorize("hasRole('AUDITOR')")
    public ApiResponse<?> suggest(
            Authentication actor, @PathVariable String id, @RequestBody SuggestionRequest request) {
        return ApiResponse.ok(reports.suggest(id, actor.getName(), request));
    }

    @PostMapping("/reports/{id}/dismiss")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> dismiss(
            Authentication actor, @PathVariable String id, @RequestBody DismissRequest request) {
        return ApiResponse.ok(reports.dismiss(id, actor.getName(), request.reason()));
    }

    @PostMapping("/reports/{id}/sanction")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> sanction(
            Authentication actor, @PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody SanctionRequest request) {
        return ApiResponse.ok(requests.run(actor.getName(), key, "REPORT_SANCTION:" + id, request,
                () -> reports.decide(id, actor.getName(), request)));
    }

    @GetMapping("/sanctions")
    public ApiResponse<?> sanctions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String userId) {
        return ApiResponse.ok(reports.sanctions(status, type, userId));
    }

    @GetMapping("/appeals")
    public ApiResponse<?> appeals(@RequestParam(required = false) String status) {
        return ApiResponse.ok(reports.appeals(status));
    }

    @PostMapping("/appeals/{id}/review")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> review(
            Authentication actor, @PathVariable String id, @RequestBody AppealReviewRequest request) {
        return ApiResponse.ok(reports.reviewAppeal(id, actor.getName(), request));
    }

    private boolean admin(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
    }

    @GetMapping("/statistics")
    public ApiResponse<?> statistics(Authentication actor, @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(required = false) String categoryId) {
        return ApiResponse.ok(statistics.query(new PlatformStatistics.Range(from, to, categoryId), actor.getName(), admin(actor)));
    }

    @GetMapping(value = "/statistics.csv", produces = "text/csv;charset=UTF-8")
    @PreAuthorize("hasRole('ADMIN')")
    public byte[] statisticsCsv(Authentication actor, @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(required = false) String categoryId) {
        var range = new PlatformStatistics.Range(from, to, categoryId);
        return ("\uFEFF" + statistics.export(range, actor.getName())).getBytes(StandardCharsets.UTF_8);
    }
}
