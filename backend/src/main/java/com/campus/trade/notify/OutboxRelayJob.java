package com.campus.trade.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 通知补发任务（§13.2「通知补发、工单补建：持久化任务到期」、ADR-07）。
 *
 * <p>每 {@code campus.notify.relay-interval-ms}（默认 5 秒）把到期的 outbox 事件投递成站内信。
 * 本任务被 {@link ScheduledTaskGuard} 保护：同一秒内重复触发直接跳过（防重入），
 * 执行结果（成功/失败/补偿重跑）全部落在 scheduled_task_log 里可查。</p>
 */
@Component
public class OutboxRelayJob
{
    private static final Logger log = LoggerFactory.getLogger(OutboxRelayJob.class);

    /** 任务名（留痕与防重入用） */
    public static final String TASK_NAME = "OUTBOX_RELAY";

    private final NotificationDispatcher dispatcher;
    private final ScheduledTaskGuard guard;

    @Value("${campus.notify.relay-limit:100}")
    private int limit = 100;

    public OutboxRelayJob(NotificationDispatcher dispatcher, ScheduledTaskGuard guard)
    {
        this.dispatcher = dispatcher;
        this.guard = guard;
    }

    /** 定时入口 */
    @Scheduled(fixedDelayString = "${campus.notify.relay-interval-ms:5000}",
            initialDelayString = "${campus.notify.relay-initial-delay-ms:5000}")
    public void relay()
    {
        runRelay(LocalDateTime.now());
    }

    /**
     * 可被管理端/测试直接调用的一次补发。
     *
     * @param reference 参考时间；测试可传未来时间验证退避到期
     */
    public ScheduledTaskGuard.TaskOutcome<NotificationDispatcher.DispatchReport> runRelay(LocalDateTime reference)
    {
        LocalDateTime at = reference == null ? LocalDateTime.now() : reference;
        return guard.run(TASK_NAME, runKey(at), () -> dispatcher.dispatchDue(at, limit));
    }

    /**
     * 管理端“立即补发”：用独立的工作单元名，保证点击一次就真正执行一次，
     * 不会被“同一秒内已经跑过”的防重入逻辑挡掉（定时调度仍走 {@link #runRelay(LocalDateTime)}）。
     */
    public ScheduledTaskGuard.TaskOutcome<NotificationDispatcher.DispatchReport> runRelayNow()
    {
        LocalDateTime at = LocalDateTime.now();
        return guard.run(TASK_NAME, "manual-" + System.nanoTime(), () -> dispatcher.dispatchDue(at, limit));
    }

    /** 工作单元 = 秒级时间窗：同一秒内的重复触发被视为同一次执行（幂等/防重入） */
    static String runKey(LocalDateTime time)
    {
        return "w" + time.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    }

    /** 供监控/日志使用：一次补发的结果摘要 */
    public static String describe(NotificationDispatcher.DispatchReport report)
    {
        if (report == null)
            return "无结果";
        String text = "取到 " + report.picked() + " 条，投递成功 " + report.delivered()
                + "，待补发 " + report.retrying() + "，待人工处理 " + report.dead();
        log.debug("通知补发：{}", text);
        return text;
    }
}
