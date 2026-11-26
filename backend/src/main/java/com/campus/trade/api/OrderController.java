package com.campus.trade.api;

import com.campus.trade.service.OrderRequests;
import com.campus.trade.service.OrderService;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orders;
    private final OrderRequests requests;

    public OrderController(OrderService orders, OrderRequests requests) {
        this.orders = orders;
        this.requests = requests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<?> create(
            Authentication actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody OrderRequest request) {
        String user = actor.getName();
        return ApiResponse.ok(
                requests.run(user, key, "create", request, () -> orders.create(user, request)));
    }

    @GetMapping
    public ApiResponse<?> list(Authentication actor) {
        return ApiResponse.ok(orders.list(actor.getName()));
    }

    @PostMapping("/{id}/seller-confirm")
    public ApiResponse<?> sellerConfirm(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody(required = false) AcceptOrderRequest proposal) {
        return accept(actor, id, proposal);
    }

    @PutMapping("/{id}/accept")
    public ApiResponse<?> accept(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody(required = false) AcceptOrderRequest proposal) {
        return ApiResponse.ok(orders.sellerConfirm(actor.getName(), id, proposal));
    }

    @RequestMapping(
            path = "/{id}/reject",
            method = {RequestMethod.PUT, RequestMethod.POST})
    public ApiResponse<?> reject(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody RejectRequest request) {
        return ApiResponse.ok(orders.reject(actor.getName(), id, request.reason()));
    }

    @PostMapping("/{id}/paid")
    public ApiResponse<?> paid(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.markPaid(actor.getName(), id));
    }

    @PostMapping({"/{id}/handover", "/{id}/deliveries"})
    public ApiResponse<?> handover(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody HandoverRequest request) {
        return ApiResponse.ok(orders.handover(actor.getName(), id, request));
    }

    @PostMapping({"/{id}/complete", "/{id}/confirm"})
    public ApiResponse<?> complete(
            Authentication actor,
            @PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody(required = false) JsonNode body) {
        String user = actor.getName();
        return ApiResponse.ok(
                requests.run(user, key, "complete/" + id, body, () -> orders.complete(user, id)));
    }

    @RequestMapping(
            path = "/{id}/cancel",
            method = {RequestMethod.PUT, RequestMethod.POST})
    public ApiResponse<?> cancel(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.cancel(actor.getName(), id));
    }

    @PostMapping("/{id}/reviews")
    public ApiResponse<?> review(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok(orders.review(actor.getName(), id, request));
    }
}
