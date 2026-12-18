package com.campus.trade.notify;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import com.campus.trade.repo.ReportRepository;
import java.util.NoSuchElementException;

/**
 * 站内信读取服务（API-24：GET /api/notifications、PUT /api/notifications/{id}/read）。
 *
 * <p>权限口径（ADR-09 / PM-01）：只返回<b>本人</b>的通知；对他人通知的已读操作一律查不到（404），
 * 不返回 403 以免泄露“这条通知存在”。所有接口都从 JWT 取当前用户 id，不接受前端传入 recipientId。</p>
 */
@Service
public class NotificationService
{
    /** 单页上限，避免一次拉全量（§9.1：服务端设置最大页大小） */
    private static final int MAX_PAGE_SIZE = 50;

    private final NotificationRepository notifications;
    private final NotificationDispatcher dispatcher;
    private final ReportRepository reports;

    public NotificationService(NotificationRepository notifications, NotificationDispatcher dispatcher, ReportRepository reports)
    {
        this.notifications = notifications;
        this.dispatcher = dispatcher;
        this.reports = reports;
    }

    /**
     * 本人的通知分页列表（FR-11-03）。
     *
     * @param userId     当前登录用户 id
     * @param page       页码，从 1 开始
     * @param pageSize   每页条数，1~50
     * @param unreadOnly 只看未读
     */
    @Transactional(readOnly = true)
    public NotificationPage list(String userId, int page, int pageSize, boolean unreadOnly)
    {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, pageSize), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(safePage - 1, safeSize);
        Page<Notification> result = unreadOnly
                ? notifications.findByRecipientIdAndReadFlagFalseOrderByCreatedAtDesc(userId, pageable)
                : notifications.findByRecipientIdOrderByCreatedAtDesc(userId, pageable);
        List<NotificationView> items = views(userId, result.getContent());
        return new NotificationPage(items, result.getTotalElements(), safePage, safeSize,
                notifications.countByRecipientIdAndReadFlagFalse(userId));
    }

    /** 未读数量（界面角标，FR-11-03） */
    @Transactional(readOnly = true)
    public long unreadCount(String userId)
    {
        return notifications.countByRecipientIdAndReadFlagFalse(userId);
    }

    /** 标记单条已读：只能标记本人的通知，重复标记幂等（已读时间保留首次） */
    @Transactional
    public NotificationView markRead(String userId, String id)
    {
        Notification n = notifications.findByIdAndRecipientId(id, userId).orElseThrow(NoSuchElementException::new);
        if (!n.isReadFlag())
        {
            n.setReadFlag(true);
            n.setReadAt(LocalDateTime.now());
            notifications.save(n);
        }
        return views(userId, List.of(n)).get(0);
    }

    private List<NotificationView> views(String userId, List<Notification> rows) {
        List<String> ids = rows.stream().filter(n -> "REPORT".equals(n.getRefType()))
                .map(Notification::getRefId).distinct().toList();
        Set<String> owned = ids.isEmpty() ? Set.of() : reports.ownedIds(userId, ids);
        return rows.stream().map(n -> NotificationView.of(n, "REPORT".equals(n.getRefType())
                && n.getRefId() != null && owned.contains(n.getRefId()))).toList();
    }

    /** 一键全部已读，返回本次实际更新条数 */
    @Transactional
    public int markAllRead(String userId)
    {
        return notifications.markAllRead(userId, LocalDateTime.now());
    }

    /** 管理端：队列积压统计 */
    public NotificationDispatcher.DispatchStats stats()
    {
        return dispatcher.stats();
    }

    /**
     * 通知视图 DTO（架构 §8.1：API 返回专用 DTO，不直接序列化实体）。
     *
     * @param read      是否已读（字段名用 read，前端更直观）
     */
    public record NotificationView(String id, String title, String content, String templateCode, String transitionCode,
                                   String refType, String refId, boolean read, String createdAt, boolean canViewReport)
    {
        static NotificationView of(Notification n, boolean canViewReport)
        {
            return new NotificationView(n.getId(), n.getTitle(), n.getContent(), n.getTemplateCode(), n.getTransitionCode(),
                    n.getRefType(), n.getRefId(), n.isReadFlag(),
                    n.getCreatedAt() == null ? null : n.getCreatedAt().toString(), canViewReport);
        }
    }

    /**
     * 一页通知。
     *
     * @param total  总条数
     * @param unread 未读总数（不受 unreadOnly 过滤影响）
     */
    public record NotificationPage(List<NotificationView> items, long total, int page, int pageSize, long unread)
    {
    }
}
