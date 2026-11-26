package com.campus.trade.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 定时任务执行保护器（ADR-08「统一调度 + 幂等补偿」、EX-06「定时任务失败 → 补偿重跑、幂等、不产生中间态」）。
 *
 * <p>两层保护：</p>
 * <ol>
 *   <li><b>进程内互斥</b>：同一任务名正在执行时，第二次进入直接 SKIPPED（防重入，避免同一进程并发跑两份）。</li>
 *   <li><b>数据库留痕 + 唯一约束</b>：(task_name, run_key) 唯一。已 SUCCEEDED 的 run_key 再次进入直接跳过（幂等）；
 *       RUNNING 且未过租约的再次进入跳过（防跨入口重入）；FAILED 或租约过期的 RUNNING 再次进入即为<b>补偿重跑</b>（attempts+1）。</li>
 * </ol>
 *
 * <p>留痕写入用独立事务（REQUIRES_NEW）：占位行先提交，业务执行期间的失败/重入都能被其他入口看到；
 * 任务内部的业务事务不受影响。</p>
 */
@Component
public class ScheduledTaskGuard
{
    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskGuard.class);

    /** 执行租约：RUNNING 超过这个时长视为执行者已崩溃，允许补偿重跑 */
    private static final Duration LEASE = Duration.ofMinutes(10);

    private final TaskRunLogRepository logs;
    private final TransactionTemplate requiresNew;
    private final Map<String, AtomicBoolean> running = new ConcurrentHashMap<>();

    public ScheduledTaskGuard(TaskRunLogRepository logs, PlatformTransactionManager transactionManager)
    {
        this.logs = logs;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 执行一次任务；任何异常都被记录为 FAILED 而不是继续外抛，避免一次失败打断整个调度器 */
    public <T> TaskOutcome<T> run(String taskName, String runKey, Supplier<T> work)
    {
        AtomicBoolean busy = running.computeIfAbsent(taskName, key -> new AtomicBoolean(false));
        if (!busy.compareAndSet(false, true))
            return new TaskOutcome<>(taskName, runKey, TaskRunStatus.SKIPPED, null, "上一次执行尚未结束，本次跳过（防重入）");
        try
        {
            TaskRunLog claimed = requiresNew.execute(status -> claim(taskName, runKey));
            if (claimed == null)
                return new TaskOutcome<>(taskName, runKey, TaskRunStatus.SKIPPED, null, "该工作单元已成功执行过，本次跳过（幂等）");
            String logId = claimed.getId();
            int attempt = claimed.getAttempts();
            try
            {
                T result = work.get();
                String message = "第 " + attempt + " 次执行成功";
                requiresNew.execute(status ->
                {
                    finish(logId, TaskRunStatus.SUCCEEDED, message);
                    return null;
                });
                return new TaskOutcome<>(taskName, runKey, TaskRunStatus.SUCCEEDED, result, message);
            }
            catch (RuntimeException ex)
            {
                String reason = truncate(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
                requiresNew.execute(status ->
                {
                    finish(logId, TaskRunStatus.FAILED, reason);
                    return null;
                });
                log.error("定时任务执行失败，已留痕等待补偿重跑：task={} runKey={} attempt={} error={}", taskName, runKey, attempt, reason);
                return new TaskOutcome<>(taskName, runKey, TaskRunStatus.FAILED, null, reason);
            }
        }
        finally
        {
            busy.set(false);
        }
    }

    /** 无返回值的任务 */
    public TaskOutcome<Void> runVoid(String taskName, String runKey, Runnable work)
    {
        return run(taskName, runKey, () ->
        {
            work.run();
            return null;
        });
    }

    /**
     * 占位：返回需要执行的那条留痕行；返回 null 表示本次应跳过。
     */
    private TaskRunLog claim(String taskName, String runKey)
    {
        LocalDateTime now = LocalDateTime.now();
        TaskRunLog existing = logs.findByTaskNameAndRunKey(taskName, runKey).orElse(null);
        if (existing == null)
        {
            TaskRunLog fresh = new TaskRunLog();
            fresh.setTaskName(taskName);
            fresh.setRunKey(runKey);
            fresh.setStatus(TaskRunStatus.RUNNING);
            fresh.setAttempts(1);
            fresh.setStartedAt(now);
            try
            {
                return logs.save(fresh);
            }
            catch (RuntimeException ex)
            {
                // 唯一约束兜底：另一个入口刚插入了同一 runKey
                log.debug("任务占位并发冲突，本次跳过：task={} runKey={}", taskName, runKey);
                return null;
            }
        }
        if (existing.getStatus() == TaskRunStatus.SUCCEEDED)
            return null;
        if (existing.getStatus() == TaskRunStatus.RUNNING
                && existing.getStartedAt() != null
                && existing.getStartedAt().isAfter(now.minus(LEASE)))
            return null;
        // FAILED 或租约过期的 RUNNING → 补偿重跑
        existing.setStatus(TaskRunStatus.RUNNING);
        existing.setAttempts(existing.getAttempts() + 1);
        existing.setStartedAt(now);
        existing.setFinishedAt(null);
        existing.setMessage("补偿重跑（第 " + existing.getAttempts() + " 次尝试）");
        return logs.save(existing);
    }

    private void finish(String logId, TaskRunStatus status, String message)
    {
        logs.findById(logId).ifPresent(row ->
        {
            row.setStatus(status);
            row.setFinishedAt(LocalDateTime.now());
            row.setMessage(message);
            logs.save(row);
        });
    }

    private static String truncate(String message)
    {
        if (message == null)
            return "未知错误";
        return message.length() <= 500 ? message : message.substring(0, 500);
    }

    /**
     * 一次任务执行的结果。
     *
     * @param result 任务返回值（SKIPPED/FAILED 时为 null）
     */
    public record TaskOutcome<T>(String taskName, String runKey, TaskRunStatus status, T result, String message)
    {
        public boolean skipped()
        {
            return status == TaskRunStatus.SKIPPED;
        }

        public boolean succeeded()
        {
            return status == TaskRunStatus.SUCCEEDED;
        }
    }
}
