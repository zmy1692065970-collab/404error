package com.campus.trade.api;

import com.campus.trade.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class OrderController {

    private final OrderService s;

    public OrderController(OrderService s) {
        this.s = s;
    }

    @PostMapping("/orders")
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody OrderRequest r) {
        return ApiResponse.ok(s.create(a.getName(), r));
    }

    @GetMapping("/orders")
    public ApiResponse<?> list(Authentication a) {
        return ApiResponse.ok(s.list(a.getName()));
    }

    @PostMapping("/orders/{id}/seller-confirm")
    public ApiResponse<?> confirm(Authentication a, @PathVariable String id) {
        return ApiResponse.ok(s.sellerConfirm(a.getName(), id));
    }

    @PostMapping("/orders/{id}/reject")
    public ApiResponse<?> reject(
        Authentication a,
        @PathVariable String id,
        @Valid @RequestBody RejectRequest r
    ) {
        return ApiResponse.ok(s.reject(a.getName(), id, r.reason()));
    }

    @PostMapping("/orders/{id}/paid")
    public ApiResponse<?> paid(Authentication a, @PathVariable String id) {
        return ApiResponse.ok(s.markPaid(a.getName(), id));
    }

    @PostMapping("/orders/{id}/handover")
    public ApiResponse<?> handover(
        Authentication a,
        @PathVariable String id,
        @Valid @RequestBody HandoverRequest r
    ) {
        return ApiResponse.ok(s.handover(a.getName(), id, r));
    }

    @PostMapping("/orders/{id}/complete")
    public ApiResponse<?> complete(Authentication a, @PathVariable String id) {
        return ApiResponse.ok(s.complete(a.getName(), id));
    }

    @PostMapping("/orders/{id}/cancel")
    public ApiResponse<?> cancel(Authentication a, @PathVariable String id) {
        return ApiResponse.ok(s.cancel(a.getName(), id));
    }

    @PostMapping("/orders/{id}/reviews")
    public ApiResponse<?> review(
        Authentication a,
        @PathVariable String id,
        @Valid @RequestBody ReviewRequest r
    ) {
        return ApiResponse.ok(s.review(a.getName(), id, r));
    }
}
