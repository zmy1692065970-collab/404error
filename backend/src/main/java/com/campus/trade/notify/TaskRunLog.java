package com.campus.trade.notify;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 定时任务执行留痕（表 scheduled_task_log），用于 ADR-08「定时任务：统一调度 + 幂等补偿」的防重入与补偿证据。
 *
 * <p>语义：<b>(task_name, run_key) 唯一</b>。run_key 表示“这一次应该执行的工作单元”
 * （时间窗、日期或业务对象 id）。同一个 run_key 重复进入时：</p>
 * <ul>
 *   <li>已有 SUCCEEDED → 直接跳过（幂等，不产生重复数据）；</li>
 *   <li>已有 RUNNING 且未超过租约（默认 10 分钟）→ 直接跳过（防并发重入）；</li>
 *   <li>已有 FAILED 或 RUNNING 已过期 → 累加 attempts 作为<b>补偿重跑</b>；</li>
 *   <li>没有记录 → 新建 RUNNING。</li>
 * </ul>
 */
@Entity
@Table(name = "scheduled_task_log",
        uniqueConstraints = @UniqueConstraint(name = "uk_scheduled_task_run", columnNames = {"task_name", "run_key"}),
        indexes = @Index(name = "idx_scheduled_task_started", columnList = "started_at"))
@Getter
@Setter
@NoArgsConstructor
public class TaskRunLog
{
    @Id
    @Column(length = 36)
    private String id = UUID.randomUUID().toString();

    /** 任务名，约定用大写常量（如 OUTBOX_RELAY、STATE_CHANGE_SCAN）或“类名.方法名” */
    @Column(name = "task_name", nullable = false, length = 120)
    private String taskName;

    /** 本次工作单元标识（时间窗 / 日期 / 对象 id），与任务名共同唯一 */
    @Column(name = "run_key", nullable = false, length = 120)
    private String runKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskRunStatus status = TaskRunStatus.RUNNING;

    /** 该工作单元已尝试次数（含失败后的补偿重跑） */
    @Column(nullable = false)
    private int attempts = 1;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    /** 结果摘要（如“投递 3 条，失败 0 条”）或失败原因，截断 500 字符 */
    @Column(length = 500)
    private String message;
}
