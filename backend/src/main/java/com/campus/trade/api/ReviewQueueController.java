package com.campus.trade.api;

import com.campus.trade.service.ItemService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/review-queue")
@PreAuthorize("hasRole('AUDITOR')")
public class ReviewQueueController {
    private final ItemService items;

    public ReviewQueueController(ItemService items) {
        this.items = items;
    }

    @GetMapping
    public ApiResponse<?> pending(Authentication actor) {
        return ApiResponse.ok(items.pending(actor.getName()));
    }

    public record ReviewAction(Long expectedVersion, String rejectReason) {}

    @GetMapping("/{id}/comparison")
    public ApiResponse<?> comparison(@PathVariable String id, @RequestParam long version, Authentication actor) {
        return ApiResponse.ok(items.comparison(id, actor.getName(), version));
    }

    @PutMapping("/{id}/claim")
    public ApiResponse<?> claim(@PathVariable String id, Authentication actor, @RequestBody ReviewAction request) {
        return ApiResponse.ok(items.claim(id, actor.getName(), request.expectedVersion()));
    }

    @PutMapping("/{id}/approve")
    public ApiResponse<?> approve(@PathVariable String id, Authentication actor, @RequestBody ReviewAction request) {
        return ApiResponse.ok(items.audit(id, actor.getName(), new AuditRequest(true, null, request.expectedVersion())));
    }

    @PutMapping("/{id}/reject")
    public ApiResponse<?> reject(
            @PathVariable String id, Authentication actor, @RequestBody ReviewAction request) {
        return ApiResponse.ok(
                items.audit(id, actor.getName(), new AuditRequest(false, request.rejectReason(), request.expectedVersion())));
    }
}
