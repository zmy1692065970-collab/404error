package com.campus.trade.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 通知投递器：把到期的 outbox 事件投递成站内信，失败按 1/5/30 分钟退避重试，最多 3 次（ADR-07、§13.1）。
 *
 * <p>投递规则：</p>
 * <ol>
 *   <li>取出 status∈{PENDING, RETRYING} 且 nextAttemptAt ≤ 参考时间 的事件（上限 limit 条）；</li>
 *   <li>投递成功 → 写一条 notification（已存在则跳过，保证消费者幂等）、事件置 DELIVERED；</li>
 *   <li>投递失败 → attempts+1，记录 lastError；
 *       未满 3 次置 RETRYING 并按 <b>1 / 5 / 30 分钟</b> 设定 nextAttemptAt；
 *       满 3 次置 DEAD（待人工处理，管理端可手动补发）。</li>
 * </ol>
 *
 * <p>参考时间可传入：正常调度用当前时间，测试用 {@code 参考时间 + N 分钟} 直接验证退避是否生效，
 * 不必在测试里 sleep。</p>
 */
@Service
public class NotificationDispatcher
{
    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final OutboxEventRepository events;
    private final NotificationRepository notifications;
    private final NotificationChannelGate gate;

    /**
     * 站内信写入用独立事务（REQUIRES_NEW）：投递任务（调度线程）与管理端/测试触发的手动投递可能<b>同时</b>
     * 处理同一条事件，唯一约束会挡住后写的那一方；把它挡在独立事务里，才不会污染外层事务
     * （否则会抛 UnexpectedRollbackException，看起来像“投递失败”，实际是幂等命中）。
     */
    private final TransactionTemplate inAppTx;

    /** 最大尝试次数（含首次投递），架构 §13.1：最多 3 次 */
    @Value("${campus.notify.max-attempts:3}")
    private int maxAttempts = 3;

    /** 退避分钟数，默认 1 / 5 / 30 */
    @Value("${campus.notify.backoff-minutes:1,5,30}")
    private String backoffMinutesConfig = "1,5,30";

    public NotificationDispatcher(OutboxEventRepository events, NotificationRepository notifications,
                                  NotificationChannelGate gate, PlatformTransactionManager transactionManager)
    {
        this.events = events;
        this.notifications = notifications;
        this.gate = gate;
        this.inAppTx = new TransactionTemplate(transactionManager);
        this.inAppTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 投递所有到期事件。
     *
     * @param reference 参考时间（正常传 now；测试可传未来时间以验证退避到期）
     * @param limit     单次最多处理条数，防止一次任务长时间占用
     */
    @Transactional
    public DispatchReport dispatchDue(LocalDateTime reference, int limit)
    {
        LocalDateTime at = reference == null ? LocalDateTime.now() : reference;
        List<OutboxEvent> due = events.findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                List.of(OutboxStatus.PENDING, OutboxStatus.RETRYING), at, PageRequest.of(0, Math.max(1, limit)));
        int delivered = 0;
        int retrying = 0;
        int dead = 0;
        for (OutboxEvent event : due)
        {
            switch (attempt(event, at))
            {
                case DELIVERED -> delivered++;
                case RETRYING -> retrying++;
                case DEAD -> dead++;
                case PENDING -> { /* 不会发生：PENDING 只在投递前出现 */ }
            }
        }
        return new DispatchReport(at, due.size(), delivered, retrying, dead);
    }

    /**
     * 只投递指定的那一条事件（管理端“通道自检 / 故障注入”用）。
     *
     * <p>与 {@link #dispatchDue} 不同，这条路径不受其它到期事件影响，
     * 因此可以把“注入的失败”精确作用在本条事件上，演示与验收可重复（Q-18）。</p>
     */
    @Transactional
    public DispatchReport dispatchOne(String eventId, LocalDateTime reference)
    {
        LocalDateTime at = reference == null ? LocalDateTime.now() : reference;
        OutboxEvent event = events.findById(eventId).orElseThrow();
        if (event.getStatus() == OutboxStatus.DELIVERED)
            return new DispatchReport(at, 0, 0, 0, 0);
        OutboxStatus result = attempt(event, at);
        return new DispatchReport(at, 1, result == OutboxStatus.DELIVERED ? 1 : 0,
                result == OutboxStatus.RETRYING ? 1 : 0, result == OutboxStatus.DEAD ? 1 : 0);
    }

    /** 管理端手动补发：把事件重新放回队列并立即尝试一次 */
    @Transactional
    public OutboxEvent requeue(String eventId, LocalDateTime reference)
    {
        OutboxEvent event = events.findById(eventId).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        event.setStatus(OutboxStatus.PENDING);
        // 回退 1 秒：避免“写入时间”与随后 dispatch 的参考时间在微秒级上相等/翻转，导致刚补发的事件仍被判为未到期
        event.setNextAttemptAt((reference == null ? now : reference).minusSeconds(1));
        event.setUpdatedAt(now);
        return events.save(event);
    }

    /** 结算投递统计（监控用，§15.4：待补发积压） */
    public DispatchStats stats()
    {
        return new DispatchStats(
                events.countByStatus(OutboxStatus.PENDING),
                events.countByStatus(OutboxStatus.RETRYING),
                events.countByStatus(OutboxStatus.DEAD),
                events.countByStatus(OutboxStatus.DELIVERED));
    }

    /**
     * 对单条事件做一次投递尝试，并落库它新的状态。
     *
     * @return 尝试后的状态（DELIVERED / RETRYING / DEAD）
     */
    private OutboxStatus attempt(OutboxEvent event, LocalDateTime reference)
    {
        LocalDateTime now = LocalDateTime.now();
        event.setUpdatedAt(now);
        try
        {
            gate.assertDeliverable(event);
            writeInApp(event, now);
            event.setStatus(OutboxStatus.DELIVERED);
            event.setDeliveredAt(now);
            event.setLastError(null);
        }
        catch (RuntimeException ex)
        {
            int attempts = event.getAttempts() + 1;
            event.setAttempts(attempts);
            event.setLastError(truncate(ex.getMessage()));
            if (attempts >= maxAttempts)
            {
                event.setStatus(OutboxStatus.DEAD);
                log.warn("通知投递失败已达上限，转入待人工处理：eventType={} attempts={} error={}",
                        event.getEventType(), attempts, ex.getMessage());
            }
            else
            {
                event.setStatus(OutboxStatus.RETRYING);
                event.setNextAttemptAt(now.plusMinutes(backoffAt(attempts)));
                log.info("通知投递失败，安排补发：eventType={} attempts={} next={} error={}",
                        event.getEventType(), attempts, event.getNextAttemptAt(), ex.getMessage());
            }
        }
        events.save(event);
        return event.getStatus();
    }

    /**
     * 写一条站内信（消费者幂等）。
     *
     * <p>并发场景：后台补发任务与管理端/测试触发的手动投递可能同时处理同一条事件。
     * 唯一约束 (event_id, recipient_id, template_code) 会挡住后写的一方，因此这里：
     * ① 先做存在性检查（快路径）；② 在<b>独立事务</b>里 saveAndFlush；③ 唯一约束冲突时按“已投递”处理。
     * 若不这样处理，冲突会发生在提交阶段，外层事务被标记 rollback-only，
     * 抛 UnexpectedRollbackException，看起来像“投递失败”，实际是幂等命中（AT-10）。</p>
     */
    private void writeInApp(OutboxEvent event, LocalDateTime now)
    {
        if (notifications.existsByEventIdAndRecipientIdAndTemplateCode(event.getId(), event.getRecipientId(), event.getEventType()))
            return;
        Notification n = new Notification();
        n.setEventId(event.getId());
        n.setRecipientId(event.getRecipientId());
        n.setTemplateCode(event.getEventType());
        n.setTransitionCode(event.getTransitionCode());
        n.setTitle(event.getTitle());
        n.setContent(event.getContent());
        n.setRefType(event.getAggregateType());
        n.setRefId(event.getAggregateId());
        n.setChannel("IN_APP");
        n.setReadFlag(false);
        n.setCreatedAt(now);
        try
        {
            inAppTx.execute(status ->
            {
                notifications.saveAndFlush(n);
                return null;
            });
        }
        catch (DataIntegrityViolationException | UnexpectedRollbackException ex)
        {
            log.debug("站内信已被另一个投递者写入，按已投递处理：eventId={} recipient={}", event.getId(), event.getRecipientId());
        }
    }

    private long backoffAt(int attempts)
    {
        int[] table = backoffMinutes();
        int index = Math.min(attempts - 1, table.length - 1);
        return index < 0 ? 1 : table[index];
    }

    private int[] backoffMinutes()
    {
        String[] parts = backoffMinutesConfig.split(",");
        int[] values = new int[parts.length];
        int count = 0;
        for (String part : parts)
            try
            {
                values[count++] = Math.max(1, Integer.parseInt(part.trim()));
            }
            catch (NumberFormatException ignored)
            {
                values[count - 1] = 1;
            }
        return count == 0 ? new int[]{1, 5, 30} : values;
    }

    private static String truncate(String message)
    {
        if (message == null)
            return "未知错误";
        return message.length() <= 500 ? message : message.substring(0, 500);
    }

    /**
     * 一次投递的结果统计。
     *
     * @param reference 参考时间
     * @param picked    本轮取到的事件数
     * @param delivered 投递成功数
     * @param retrying  安排补发数
     * @param dead      转入待人工处理数
     */
    public record DispatchReport(LocalDateTime reference, int picked, int delivered, int retrying, int dead)
    {
    }

    /**
     * 队列积压统计，对应架构 §15.4「监测……待补发积压」。
     *
     * @param pending   待投递
     * @param retrying  待补发
     * @param dead      待人工处理
     * @param delivered 历史已投递
     */
    public record DispatchStats(long pending, long retrying, long dead, long delivered)
    {
    }
}
