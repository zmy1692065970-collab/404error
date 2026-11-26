package com.campus.trade.api;

import com.campus.trade.service.ReportService;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 本人治理记录。账号被封禁时仍可登录并查看自己的处置、提交申诉（架构 12.1）。
 */
@RestController
@RequestMapping("/api/me")
public class GovernanceSelfController {
    private final ReportService reports;

    public GovernanceSelfController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/sanctions")
    public ApiResponse<?> sanctions(Authentication actor) {
        return ApiResponse.ok(reports.mySanctions(actor.getName()));
    }

    @GetMapping("/appeals")
    public ApiResponse<?> appeals(Authentication actor) {
        return ApiResponse.ok(reports.myAppeals(actor.getName()));
    }
}
