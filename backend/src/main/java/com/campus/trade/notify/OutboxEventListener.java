package com.campus.trade.notify;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 业务事件 → outbox 的落库器。
 *
 * <p>为什么用 {@code @TransactionalEventListener(AFTER_COMMIT)}：</p>
 * <ul>
 *   <li>业务方法成功返回后（事务已提交）才真正写事件，替 S1~S4 的代码省掉一行改动，
 *       也不需要修改组员正在修改的 ItemService / OrderService 源码——S5 的采集点全部在本包内。</li>
 *   <li>业务事务回滚时事件根本不会落库，不会出现“订单没建成但通知已发”的脏通知。</li>
 *   <li>{@code fallbackExecution = true}：采集点若在事务外触发（如扫描补偿、管理端演示接口），
 *       事件立即写库而不是被静默丢弃。</li>
 * </ul>
 *
 * <p>去重与补发由 {@link OutboxWriter} + {@link OutboxRelayJob} 负责，这里不重复处理。</p>
 */
@Component
public class OutboxEventListener
{
    private final OutboxWriter writer;

    public OutboxEventListener(OutboxWriter writer)
    {
        this.writer = writer;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationDraft(NotificationDraft draft)
    {
        writer.write(draft);
    }
}
