package com.campus.trade.api;

import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import com.campus.trade.service.ItemService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 管理端接口：商品审核、举报处理、平台数据概览。
 * 整个类只对 ADMIN / AUDITOR 开放（类上的 @PreAuthorize）。
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAnyRole('ADMIN','AUDITOR')")
public class AdminController
{
    private final ItemRepository items;
    private final ReportRepository reports;
    private final ItemService service;
    public AdminController(ItemRepository i, ReportRepository r, ItemService s)
    {
        items = i;
        reports = r;
        service = s;
    }

    /** 待审核商品列表，按创建时间倒序 */
    @GetMapping("/items/pending")
    public ApiResponse<?> pending()
    {
        return ApiResponse.ok(items.findByStatusOrderByCreatedAtDesc(ItemStatus.PENDING_REVIEW));
    }

    /**
     * 审核商品：通过则上架（LISTED），驳回则记录理由（REJECTED）。
     * 审核人不能是商品卖家，且商品必须处于待审核状态，否则抛异常（见 ItemService.audit）。
     */
    @PostMapping("/items/{id}/audit")
    public ApiResponse<?> audit(Authentication a, @PathVariable String id, @Valid @RequestBody AuditRequest r)
    {
        return ApiResponse.ok(service.audit(id, a.getName(), r));
    }

    /** 待处理举报列表，按时间倒序 */
    @GetMapping("/reports")
    public ApiResponse<?> reports()
    {
        return ApiResponse.ok(reports.findByStatusOrderByCreatedAtDesc(ReportStatus.PENDING));
    }

    /**
     * 处理举报：effective=true 记为成立（EFFECTIVE），false 记驳回（DISMISSED），并登记处理人与时间。
     */
    @PostMapping("/reports/{id}/resolve")
    public ApiResponse<?> resolve(Authentication a, @PathVariable String id, @RequestParam boolean effective)
    {
        var x = reports.findById(id).orElseThrow();
        x.setStatus(effective ? ReportStatus.EFFECTIVE : ReportStatus.DISMISSED);
        x.setReviewerId(a.getName());
        x.setReviewedAt(java.time.LocalDateTime.now());
        return ApiResponse.ok(reports.save(x));
    }

    /** 平台概览：待审商品数、在售商品数、待处理举报数 */
    @GetMapping("/summary")
    public ApiResponse<?> summary()
    {
        return ApiResponse.ok(Map.of("pendingItems", items.findByStatusOrderByCreatedAtDesc(ItemStatus.PENDING_REVIEW).size(), "listedItems", items.findByStatusOrderByCreatedAtDesc(ItemStatus.LISTED).size(), "pendingReports", reports.findByStatusOrderByCreatedAtDesc(ReportStatus.PENDING).size()));
    }
}