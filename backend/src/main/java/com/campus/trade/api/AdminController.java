package com.campus.trade.api;

import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import com.campus.trade.service.ItemService;

import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
public class AdminController {

    private final ItemRepository items;
    private final ReportRepository reports;
    private final ItemService service;

    public AdminController(ItemRepository i, ReportRepository r, ItemService s) {
        items = i;
        reports = r;
        service = s;
    }

    @GetMapping("/items/pending")
    public ApiResponse<?> pending(Authentication actor) {
        return ApiResponse.ok(service.pending(actor.getName()));
    }

    @PostMapping("/items/{id}/audit")
    public ApiResponse<?> audit(
            Authentication a, @PathVariable String id, @Valid @RequestBody AuditRequest r) {
        return ApiResponse.ok(service.audit(id, a.getName(), r));
    }

    /** 举报相关接口见 {@link AdminGovernanceController}，此处仅保留数量汇总。 */
    @GetMapping("/summary")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> summary() {
        return ApiResponse.ok(
                Map.of(
                        "pendingItems",
                        items.findByStatusOrderByCreatedAtDesc(ItemStatus.PENDING_REVIEW).size(),
                        "listedItems",
                        items.findByStatusOrderByCreatedAtDesc(ItemStatus.LISTED).size(),
                        "pendingReports",
                        reports.countByStatus(ReportStatus.PENDING)
                                + reports.countByStatus(ReportStatus.VERIFYING),
                        "appealingReports",
                        reports.countByStatus(ReportStatus.APPEALING)));
    }
}
