package com.campus.trade.api;

import com.campus.trade.service.ConsultationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/consultations")
@PreAuthorize("hasAuthority('TRADE_HISTORY')")
public class ConsultationController {
    private final ConsultationService consultations;

    public ConsultationController(ConsultationService consultations) {
        this.consultations = consultations;
    }

    public record OpenRequest(@NotBlank(message = "请选择商品") String itemId) {}
    public record MessageRequest(@NotBlank(message = "请输入消息内容")
            @Size(max = 1000, message = "消息最多可输入1000个字符") String content) {}

    @PostMapping
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> open(Authentication auth, @Valid @RequestBody OpenRequest request) {
        return ApiResponse.ok(consultations.open(auth.getName(), request.itemId()));
    }

    @GetMapping
    public ApiResponse<?> list(Authentication auth) {
        return ApiResponse.ok(consultations.list(auth.getName()));
    }

    @GetMapping("/unread-count")
    public ApiResponse<?> unreadCount(Authentication auth) {
        return ApiResponse.ok(consultations.unreadCount(auth.getName()));
    }

    @GetMapping("/{id}/messages")
    public ApiResponse<?> messages(Authentication auth, @PathVariable String id) {
        return ApiResponse.ok(consultations.messages(auth.getName(), id));
    }

    @PostMapping("/{id}/messages")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> send(Authentication auth, @PathVariable String id,
            @Valid @RequestBody MessageRequest request) {
        return ApiResponse.ok(consultations.send(auth.getName(), id, request.content()));
    }

    @PostMapping("/{id}/items")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> shareItem(Authentication auth, @PathVariable String id, @Valid @RequestBody OpenRequest request) {
        consultations.shareItem(auth.getName(), id, request.itemId());
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/read/{through}")
    public ApiResponse<?> read(Authentication auth, @PathVariable String id, @PathVariable long through) {
        consultations.markRead(auth.getName(), id, through);
        return ApiResponse.ok();
    }
}
