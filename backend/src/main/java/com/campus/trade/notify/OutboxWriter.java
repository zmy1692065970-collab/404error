package com.campus.trade.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 通知事件写入器：把 {@link NotificationDraft} 去重后写进 event_outbox。
 *
 * <p>为什么去重放在写入端：event_outbox 上 dedupe_key 唯一，同一业务事实（同事件类型 + 同对象 + 同接收人）
 * 无论被采集多少次（事务后置旁路一次、状态扫描补偿多次）都只会有一条事件，
 * 因此站内信也就不会重复（QA-11 / AT-10）。</p>
 *
 * <p>事务语义（ADR-07）：</p>
 * <ul>
 *   <li>{@link #write(NotificationDraft)}：<b>独立事务</b>（REQUIRES_NEW）。业务事务提交后才写事件，
 *       写失败不会污染也不回滚已提交的业务数据。当前 S5 的旁路采集与扫描补偿都用它。</li>
 *   <li>{@link #writeInTransaction(NotificationDraft)}：<b>加入调用方事务</b>。
 *       架构要求“业务事务内保存 outbox 事件”，S1~S4 各模块把转换点合并进来后应改调这个入口，
 *       保证 outbox 与业务数据同事务提交（通知与 outbox 写入本身无法持久化则业务回滚）。</li>
 * </ul>
 */
@Component
public class OutboxWriter
{
    private static final Logger log = LoggerFactory.getLogger(OutboxWriter.class);

    private final OutboxEventRepository events;
    private final TransactionTemplate requiresNew;

    public OutboxWriter(OutboxEventRepository events, PlatformTransactionManager transactionManager)
    {
        this.events = events;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 独立事务写入：已存在同一去重键则跳过。
     *
     * <p>并发安全：实时采集（AOP 旁路，业务线程）与扫描补偿（调度线程）可能<b>同时</b>为同一个
     * 业务事实写事件。唯一约束会挡住后写的那一方；这里把“写冲突”统一视为“别人已经写过了”，
     * 返回 false 而不是把异常抛给业务线程，也不让事件丢失（赢家的那一行已经在库里）。
     * 这也是本分支实测出的一次真实竞态（见 docs/S5-验收记录.md）。</p>
     *
     * @return true 表示本次确实新增了一条事件
     */
    public boolean write(NotificationDraft draft)
    {
        if (!isWritable(draft))
            return false;
        if (events.existsByDedupeKey(draft.dedupeKey()))
            return false;
        try
        {
            return Boolean.TRUE.equals(requiresNew.execute(status ->
            {
                // saveAndFlush：把唯一约束冲突挡在本事务内部，便于按“重复”处理
                events.saveAndFlush(toEntity(draft));
                return true;
            }));
        }
        catch (RuntimeException ex)
        {
            // 写入失败有两种可能：① 并发下别人抢先写了同一事件（唯一约束/行锁冲突）；
            // ② 真的写不进去（连接、磁盘等）。用“查询确认”区分二者：
            // 事件已在库里就按重复处理，否则把异常抛出去，让上层留痕而不是静默丢掉通知。
            if (events.existsByDedupeKey(draft.dedupeKey()))
            {
                log.debug("outbox 并发写入冲突，按重复处理：{}（{}）", draft.dedupeKey(), ex.getClass().getSimpleName());
                return false;
            }
            throw ex;
        }
    }

    /**
     * 加入调用方事务写入（ADR-07 推荐形态：outbox 与业务数据同事务）。
     *
     * <p>调用点必须已经处于事务中，否则抛 {@link IllegalStateException}，
     * 避免“以为同事务、实际各写各的”。</p>
     */
    public boolean writeInTransaction(NotificationDraft draft)
    {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("writeInTransaction 必须在业务事务内调用；事务外请用 write(...)");
        return insertIfAbsent(draft);
    }

    private boolean isWritable(NotificationDraft draft)
    {
        return draft != null && draft.dedupeKey() != null && draft.recipientId() != null;
    }

    private boolean insertIfAbsent(NotificationDraft draft)
    {
        if (!isWritable(draft))
            return false;
        if (events.existsByDedupeKey(draft.dedupeKey()))
            return false;
        try
        {
            events.saveAndFlush(toEntity(draft));
            return true;
        }
        catch (DataIntegrityViolationException ex)
        {
            // 并发下唯一约束兜底：另一个采集者已经写入同一事件，本次视为重复
            log.debug("outbox 去重命中：{}", draft.dedupeKey());
            return false;
        }
    }

    /** 把草案转成实体；状态固定为 PENDING、下次投递时间为当前时间 */
    private OutboxEvent toEntity(NotificationDraft d)
    {
        OutboxEvent e = new OutboxEvent();
        e.setDedupeKey(d.dedupeKey());
        e.setEventType(d.eventType());
        e.setTransitionCode(d.transitionCode());
        e.setAggregateType(d.aggregateType());
        e.setAggregateId(d.aggregateId());
        e.setRecipientId(d.recipientId());
        e.setTitle(d.title());
        e.setContent(d.content());
        e.setPayload(d.payload());
        e.setStatus(OutboxStatus.PENDING);
        e.setAttempts(0);
        // 初次投递时间回退 1 秒：写入时间与“紧随其后的那次投递”的参考时间可能落在同一微秒上，
        // 若写成 now，会被判定为“还没到期”而漏掉本轮投递。回退 1 秒后任何晚于写入时刻的参考时间都能取到它。
        e.setNextAttemptAt(java.time.LocalDateTime.now().minusSeconds(1));
        return e;
    }
}
