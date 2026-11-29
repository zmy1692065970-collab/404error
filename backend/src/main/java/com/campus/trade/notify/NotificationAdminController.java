package com.campus.trade.notify;

import com.campus.trade.api.ApiResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 通知运维接口（管理端）：待补发队列、手动补发、任务执行留痕、故障注入自检。
 *
 * <p>架构依据：§13.2「通知补发、工单补建：持久化任务到期，保存尝试次数、下次时间与人工处理状态」、
 * §15.4「监测……待补发积压」、AT-10「通知失败、任务重启、消息重复处理」。</p>
 *
 * <p>权限：整个类只对 ADMIN 开放；审核员（AUDITOR）可以收到提醒通知，但不能操作补发队列。</p>
 */
@RestController
@RequestMapping("/api/admin/notifications")
@PreAuthorize("hasRole('ADMIN')")
public class NotificationAdminController
{
    private final OutboxEventRepository events;
    private final NotificationDispatcher dispatcher;
    private final NotificationService notifications;
    private final OutboxWriter writer;
    private final NotificationChannelGate gate;
    private final OutboxRelayJob relayJob;
    private final StateChangeScannerJob scannerJob;
    private final TaskRunLogRepository taskLogs;

    public NotificationAdminController(OutboxEventRepository events, NotificationDispatcher dispatcher,
                                       NotificationService notifications, OutboxWriter writer,
                                       NotificationChannelGate gate, OutboxRelayJob relayJob,
                                       StateChangeScannerJob scannerJob, TaskRunLogRepository taskLogs)
    {
        this.events = events;
        this.dispatcher = dispatcher;
        this.notifications = notifications;
        this.writer = writer;
        this.gate = gate;
        this.relayJob = relayJob;
        this.scannerJob = scannerJob;
        this.taskLogs = taskLogs;
    }

    /**
     * 补发队列：按状态列出事件（默认 RETRYING 待补发）。
     *
     * @param status PENDING / RETRYING / DEAD / DELIVERED，留空则不限
     */
    @GetMapping("/outbox")
    public ApiResponse<List<OutboxView>> outbox(@RequestParam(required = false) String status,
                                                @RequestParam(defaultValue = "50") int limit)
    {
        int safeLimit = Math.min(Math.max(1, limit), 200);
        PageRequest page = PageRequest.of(0, safeLimit);
        List<OutboxEvent> rows;
        if (status == null || status.isBlank())
            rows = events.findAllByOrderByCreatedAtDesc(page);
        else
            rows = events.findByStatusOrderByCreatedAtDesc(OutboxStatus.valueOf(status.toUpperCase()), page);
        List<OutboxView> views = new ArrayList<>();
        for (OutboxEvent event : rows)
            views.add(OutboxView.of(event));
        return ApiResponse.ok(views);
    }

    /** 积压统计（DEAD 即“待人工处理”，需要 P1 告警关注） */
    @GetMapping("/stats")
    public ApiResponse<NotificationDispatcher.DispatchStats> stats()
    {
        return ApiResponse.ok(notifications.stats());
    }

    /** 立即执行一次补发任务（不等定时器），返回本轮投递结果 */
    @PostMapping("/relay")
    public ApiResponse<?> relay()
    {
        return ApiResponse.ok(relayJob.runRelayNow());
    }

    /** 立即执行一次状态扫描补偿，返回新增事件数 */
    @PostMapping("/scan")
    public ApiResponse<?> scan()
    {
        return ApiResponse.ok(scannerJob.runScan(LocalDateTime.now()));
    }

    /** 手动补发：把指定事件重新放回队列并立即尝试 */
    @PostMapping("/outbox/{id}/retry")
    public ApiResponse<?> retry(@PathVariable String id)
    {
        OutboxEvent event = dispatcher.requeue(id, LocalDateTime.now());
        NotificationDispatcher.DispatchReport report = dispatcher.dispatchDue(LocalDateTime.now(), 50);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("eventId", event.getId());
        result.put("status", events.findById(id).map(e -> e.getStatus().name()).orElse("UNKNOWN"));
        result.put("attempts", events.findById(id).map(OutboxEvent::getAttempts).orElse(0));
        result.put("nextAttemptAt", events.findById(id).map(e -> e.getNextAttemptAt() == null ? null : e.getNextAttemptAt().toString()).orElse(null));
        result.put("lastError", events.findById(id).map(OutboxEvent::getLastError).orElse(null));
        result.put("report", report);
        result.put("stats", dispatcher.stats());
        return ApiResponse.ok(result);
    }

    /**
     * 通道自检 / 故障注入演示（写一条只发给自己的测试通知并立即投递）。
     *
     * @param failTimes 先注入 N 次通道故障；>0 时该事件会进入待补发（RETRYING）或待人工处理（DEAD），
     *                  用于演示「通知失败不影响主流程、进入待补发队列、可手动补发」。
     *                  为了结果可重复，这里只投递本条事件（{@code dispatchOne}），不会被其它到期事件消耗注入。
     */
    @PostMapping("/self-test")
    public ApiResponse<?> selfTest(Authentication auth, @RequestParam(defaultValue = "0") int failTimes)
    {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        NotificationDraft draft = new NotificationDraft(
                "SELF_TEST:" + UUID.randomUUID(), "SELF_TEST", null, "ACCOUNT", auth.getName(), auth.getName(),
                "通知通道自检", "这是一条由管理端触发自检产生的站内通知（" + stamp + "）。",
                "selfTest=true");
        boolean created = writer.write(draft);
        if (failTimes > 0)
            gate.injectFailure(failTimes);
        OutboxEvent event = events.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 200)).stream()
                .filter(e -> e.getDedupeKey().equals(draft.dedupeKey())).findFirst().orElse(null);
        NotificationDispatcher.DispatchReport report = event == null
                ? new NotificationDispatcher.DispatchReport(LocalDateTime.now(), 0, 0, 0, 0)
                : dispatcher.dispatchOne(event.getId(), LocalDateTime.now());
        OutboxEvent after = event == null ? null : events.findById(event.getId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("injectedFailures", failTimes);
        result.put("event", after == null ? null : OutboxView.of(after));
        result.put("report", report);
        result.put("stats", dispatcher.stats());
        return ApiResponse.ok(result);
    }

    /** 定时任务执行留痕：防重入/幂等/补偿重跑的证据 */
    @GetMapping("/tasks")
    public ApiResponse<List<TaskRunView>> tasks()
    {
        List<TaskRunView> views = new ArrayList<>();
        for (TaskRunLog row : taskLogs.findTop100ByOrderByStartedAtDesc())
            views.add(TaskRunView.of(row));
        return ApiResponse.ok(views);
    }

    /**
     * 补发队列视图 DTO（不直接序列化实体：架构 §8.1 第 5 条）。
     */
    public record OutboxView(String id, String eventType, String transitionCode, String aggregateType, String aggregateId,
                             String recipientId, String title, String status, int attempts, String nextAttemptAt,
                             String lastError, String createdAt, String deliveredAt)
    {
        static OutboxView of(OutboxEvent e)
        {
            return new OutboxView(e.getId(), e.getEventType(), e.getTransitionCode(), e.getAggregateType(), e.getAggregateId(),
                    e.getRecipientId(), e.getTitle(), e.getStatus() == null ? null : e.getStatus().name(), e.getAttempts(),
                    e.getNextAttemptAt() == null ? null : e.getNextAttemptAt().toString(), e.getLastError(),
                    e.getCreatedAt() == null ? null : e.getCreatedAt().toString(),
                    e.getDeliveredAt() == null ? null : e.getDeliveredAt().toString());
        }
    }

    /**
     * 定时任务留痕视图 DTO。
     */
    public record TaskRunView(String taskName, String runKey, String status, int attempts, String startedAt,
                              String finishedAt, String message)
    {
        static TaskRunView of(TaskRunLog row)
        {
            return new TaskRunView(row.getTaskName(), row.getRunKey(), row.getStatus() == null ? null : row.getStatus().name(),
                    row.getAttempts(), row.getStartedAt() == null ? null : row.getStartedAt().toString(),
                    row.getFinishedAt() == null ? null : row.getFinishedAt().toString(), row.getMessage());
        }
    }
}
