package com.campus.trade.notify;

import com.campus.trade.api.ApiResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 站内通知接口（API-24：GET /api/notifications、PUT /api/notifications/{id}/read），
 * 另外补充未读数与一键已读（FR-11-03）。
 *
 * <p>全部只作用于<b>当前登录用户本人</b>：用户 id 取自 JWT 的 subject，接口不接受前端传入 recipientId，
 * 因此无法通过改参数读取别人的通知（ADR-09 对象级鉴权）。</p>
 *
 * <p>与合并分支的关系：合并目标分支已有一个同名的 {@code api.NotificationController}（映射
 * {@code /api/me/notifications}，读 {@code s1_notification}）。两个类简单名相同会让 Spring 默认 bean 名冲突，
 * 因此这里显式指定 bean 名为 {@code s5NotificationController}；路径不同（{@code /api/notifications}），
 * 两套接口可以并存，由前端选择使用哪一套。</p>
 */
@RestController("s5NotificationController")
@RequestMapping("/api/notifications")
public class NotificationController
{
    private final NotificationService service;

    public NotificationController(NotificationService service)
    {
        this.service = service;
    }

    /**
     * 本人通知分页列表。
     *
     * @param page       页码（从 1 开始，默认 1）
     * @param pageSize   每页条数（默认 10，服务端上限 50）
     * @param unreadOnly 只看未读
     */
    @GetMapping
    public ApiResponse<NotificationService.NotificationPage> list(Authentication auth,
                                                                  @RequestParam(defaultValue = "1") int page,
                                                                  @RequestParam(defaultValue = "10") int pageSize,
                                                                  @RequestParam(defaultValue = "false") boolean unreadOnly)
    {
        return ApiResponse.ok(service.list(auth.getName(), page, pageSize, unreadOnly));
    }

    /** 未读数量（顶栏角标） */
    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Object>> unreadCount(Authentication auth)
    {
        return ApiResponse.ok(Map.of("unread", service.unreadCount(auth.getName())));
    }

    /** 标记单条已读：只能标记本人的；他人通知返回 404（不泄露存在性） */
    @PutMapping("/{id}/read")
    public ApiResponse<NotificationService.NotificationView> read(Authentication auth, @PathVariable String id)
    {
        return ApiResponse.ok(service.markRead(auth.getName(), id));
    }

    /** 一键全部已读 */
    @PutMapping("/read-all")
    public ApiResponse<Map<String, Object>> readAll(Authentication auth)
    {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("updated", service.markAllRead(auth.getName()));
        result.put("unread", service.unreadCount(auth.getName()));
        return ApiResponse.ok(result);
    }
}
