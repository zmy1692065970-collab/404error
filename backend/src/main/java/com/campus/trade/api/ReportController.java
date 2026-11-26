package com.campus.trade.api;

import com.campus.trade.service.ReportEvidenceStore;
import com.campus.trade.service.ReportService;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** 学生侧举报入口：只返回本人举报摘要，不暴露审核员建议或他人身份。 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {
    private final ReportService reports;
    private final ReportEvidenceStore evidence;

    public ReportController(ReportService reports, ReportEvidenceStore evidence) {
        this.reports = reports;
        this.evidence = evidence;
    }

    @PostMapping
    public ApiResponse<?> create(Authentication actor, @RequestBody ReportRequest request) {
        return ApiResponse.ok(reports.create(actor.getName(), request));
    }

    @GetMapping("/mine")
    public ApiResponse<?> mine(Authentication actor) {
        return ApiResponse.ok(reports.mine(actor.getName()));
    }

    @GetMapping("/{id}")
    public ApiResponse<?> detail(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(reports.mineOne(id, actor.getName()));
    }

    @PostMapping("/{id}/appeal")
    public ApiResponse<?> appeal(
            Authentication actor, @PathVariable String id, @RequestBody AppealRequest request) {
        return ApiResponse.ok(reports.appeal(id, actor.getName(), request.reason()));
    }

    @PostMapping("/{id}/evidence")
    public ApiResponse<?> supplement(
            Authentication actor, @PathVariable String id, @RequestBody EvidenceSupplementRequest request) {
        return ApiResponse.ok(reports.supplement(id, actor.getName(), request.evidence()));
    }

    @PostMapping("/evidence")
    public ApiResponse<?> uploadEvidence(
            Authentication actor, @RequestParam MultipartFile file) {
        return ApiResponse.ok(Map.of("id", evidence.upload(actor.getName(), file)));
    }
}
