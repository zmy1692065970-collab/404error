package com.campus.trade.api;

import com.campus.trade.service.OrderService;
import com.campus.trade.service.ConsultationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AfterSalesController {
    private final OrderService orders;

    private final ConsultationService consultations;

    public AfterSalesController(OrderService orders, ConsultationService consultations) {
        this.orders = orders;
        this.consultations = consultations;
    }

    public record Reason(@NotBlank @Size(max=255) String reason) {}

    @PostMapping("/orders/{id}/termination")
    public ApiResponse<?> termination(Authentication actor, @PathVariable String id, @Valid @RequestBody Reason request) {
        return ApiResponse.ok(orders.termination(actor.getName(), id, request.reason(), false));
    }

    @PostMapping("/orders/{id}/termination/agree")
    public ApiResponse<?> agree(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.termination(actor.getName(), id, null, true));
    }

    @PostMapping("/orders/{id}/termination/withdraw")
    public ApiResponse<?> withdraw(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.withdrawTermination(actor.getName(), id));
    }

    @PostMapping("/orders/{id}/termination/chat")
    public ApiResponse<?> chat(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(consultations.openForTermination(actor.getName(), id));
    }

    @PostMapping("/orders/{id}/returns")
    public ApiResponse<?> apply(Authentication actor, @PathVariable String id, @Valid @RequestBody Reason request) {
        return ApiResponse.ok(orders.requestReturn(actor.getName(), id, request.reason()));
    }

    @PostMapping("/orders/{id}/returns/accept")
    public ApiResponse<?> accept(Authentication actor, @PathVariable String id, @Valid @RequestBody Reason request) {
        return ApiResponse.ok(orders.respondReturn(actor.getName(), id, request.reason(), true));
    }

    @PostMapping("/orders/{id}/returns/refuse")
    public ApiResponse<?> refuse(Authentication actor, @PathVariable String id, @Valid @RequestBody Reason request) {
        return ApiResponse.ok(orders.respondReturn(actor.getName(), id, request.reason(), false));
    }

    @PostMapping("/orders/{id}/returns/receive")
    public ApiResponse<?> receive(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.receiveReturn(actor.getName(), id));
    }

    @GetMapping("/orders/{id}/returns")
    public ApiResponse<?> detail(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(orders.cases(actor.getName(), id));
    }

    @GetMapping("/admin/disputes")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> disputes() { return ApiResponse.ok(orders.cases(null, null)); }

    public enum Decision { UPHOLD, REVOKE }
    public record Ruling(@jakarta.validation.constraints.NotNull Decision decision, @NotBlank @Size(max=255) String reason) {}

    @PostMapping("/admin/disputes/{id}/decision")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> decide(Authentication actor, @PathVariable String id, @Valid @RequestBody Ruling ruling) {
        return ApiResponse.ok(orders.decideDispute(actor.getName(), id, ruling.reason(), ruling.decision() == Decision.UPHOLD));
    }
}
