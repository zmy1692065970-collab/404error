package com.campus.trade.api;

import com.campus.trade.service.RestockService;
import java.math.BigDecimal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/me/restock-subscriptions")
public class RestockController {
    private final RestockService service;

    public RestockController(RestockService service) { this.service = service; }

    public record SubscribeRequest(String categoryId, String title, BigDecimal maxPrice) {}
    public record BudgetRequest(BigDecimal maxPrice) {}

    @GetMapping
    @PreAuthorize("hasAuthority('TRADE_HISTORY')")
    public ApiResponse<?> list(Authentication actor) { return ApiResponse.ok(service.list(actor.getName())); }

    @PostMapping
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> subscribe(Authentication actor, @RequestBody SubscribeRequest request) {
        service.subscribe(actor.getName(), request.categoryId(), request.title(), request.maxPrice());
        return ApiResponse.ok();
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> update(Authentication actor, @PathVariable String id, @RequestBody BudgetRequest request) {
        service.setBudget(actor.getName(), id, request.maxPrice());
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('TRADE_HISTORY')")
    public ApiResponse<?> cancel(Authentication actor, @PathVariable String id) {
        service.cancel(actor.getName(), id);
        return ApiResponse.ok();
    }
}
