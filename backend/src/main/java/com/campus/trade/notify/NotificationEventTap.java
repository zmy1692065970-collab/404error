package com.campus.trade.notify;

import com.campus.trade.api.AuditRequest;
import com.campus.trade.api.HandoverRequest;
import com.campus.trade.api.OrderRequest;
import com.campus.trade.domain.HandoverRecord;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.domain.OrderTicket;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 通知事件采集点（事务后置旁路）：在不修改 S1~S4 业务类源码的前提下，把“会影响用户的状态变化”翻译成通知事件。
 *
 * <p>为什么用 AOP 而不是直接在 ItemService / OrderService 里加一行：</p>
 * <ul>
 *   <li>组员正在并行修改这两支服务（S1 发布审核、S3 交易闭环），S5 若改同一文件会持续冲突；</li>
 *   <li>通知是横切关注点，采集点集中在 S5 自己的包里，合并后若要改成“业务事务内直接写 outbox”，
 *       只需在这些业务方法里加一行 {@code outboxWriter.writeInTransaction(...)} 并删除对应 advice，
 *       对业务逻辑本身零改动。</li>
 * </ul>
 *
 * <p>采集到的事件通过 {@link ApplicationEventPublisher} 发布，由 {@link OutboxEventListener}
 * 在事务<b>提交后</b>落库（见该类的注释）。业务方法抛异常时不会走到这里，因此不会产生脏通知。</p>
 *
 * <p>采集范围与 {@link NotificationTemplates#TRANSITIONS} 中标注“已接入”的转换一一对应；
 * 未被采集的转换（S1/S3/S4 尚未实现的），由 {@link StateChangeScannerJob} 按状态补偿采集，
 * 或在相应模块落地后按同一模板补 advice。</p>
 */
@Aspect
@Component
public class NotificationEventTap
{
    private static final Logger log = LoggerFactory.getLogger(NotificationEventTap.class);

    private final ApplicationEventPublisher publisher;
    private final ItemRepository items;
    private final OrderRepository orders;

    public NotificationEventTap(ApplicationEventPublisher publisher, ItemRepository items, OrderRepository orders)
    {
        this.publisher = publisher;
        this.items = items;
        this.orders = orders;
    }

    // ------------------------------------------------------------------
    // 商品：提交审核 / 审核通过 / 审核驳回
    // ------------------------------------------------------------------

    /** 卖家提交审核 → 通知卖家（SMI-01-ST-02 草稿提交；ST-05 驳回后重提） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.ItemService.submit(..)) && args(id, user)", returning = "item")
    public void afterItemSubmit(String id, String user, Object item)
    {
        if (!(item instanceof Item published) || published.getStatus() != ItemStatus.PENDING_REVIEW)
            return;
        boolean resubmitted = published.getRejectReason() != null && !published.getRejectReason().isBlank();
        publish(NotificationTemplates.itemSubmitted(published, resubmitted ? "SMI-01-ST-05" : "SMI-01-ST-02"));
    }

    /** 审核员给出结论 → 通知卖家（SMI-01-ST-03 通过 / ST-04 驳回，驳回必带理由） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.ItemService.audit(..)) && args(id, auditor, request)", returning = "item")
    public void afterItemAudit(String id, String auditor, AuditRequest request, Object item)
    {
        if (!(item instanceof Item audited))
            return;
        if (audited.getStatus() == ItemStatus.LISTED)
            publish(NotificationTemplates.itemApproved(audited));
        else if (audited.getStatus() == ItemStatus.REJECTED)
            publish(NotificationTemplates.itemRejected(audited));
    }

    // ------------------------------------------------------------------
    // 订单：下单 / 接受 / 拒绝 / 取消 / 交付登记 / 线下收款 / 确认收货
    // ------------------------------------------------------------------

    /** 买家下单成功 → 通知卖家确认（SMO-01-ST-14 / SMI-01-ST-06） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.create(..)) && args(buyer, request)", returning = "order")
    public void afterOrderCreate(String buyer, OrderRequest request, Object order)
    {
        if (order instanceof OrderTicket created)
            publish(NotificationTemplates.orderCreated(created, itemTitle(created.getItemId())));
    }

    /** 卖家接受订单 → 通知买家（SMO-01-ST-15） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.sellerConfirm(..)) && args(user, id)", returning = "order")
    public void afterOrderAccept(String user, String id, Object order)
    {
        if (order instanceof OrderTicket accepted)
            publish(NotificationTemplates.orderAccepted(accepted, itemTitle(accepted.getItemId())));
    }

    /** 卖家拒绝订单 → 通知买家（SMO-01-ST-17） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.reject(..)) && args(user, id, reason)", returning = "order")
    public void afterOrderReject(String user, String id, String reason, Object order)
    {
        if (order instanceof OrderTicket rejected)
            publish(NotificationTemplates.orderCancelled(rejected, itemTitle(rejected.getItemId()), rejected.getBuyerId(), reason, "SMO-01-ST-17"));
    }

    /** 买家或卖家取消订单 → 通知交易对手方（SMO-01-ST-16） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.cancel(..)) && args(user, id)", returning = "order")
    public void afterOrderCancel(String user, String id, Object order)
    {
        if (!(order instanceof OrderTicket cancelled))
            return;
        String counterpart = user != null && user.equals(cancelled.getBuyerId()) ? cancelled.getSellerId() : cancelled.getBuyerId();
        publish(NotificationTemplates.orderCancelled(cancelled, itemTitle(cancelled.getItemId()), counterpart, cancelled.getCancelReason(), "SMO-01-ST-16"));
    }

    /** 卖家登记交付 → 通知买家确认收货（FR-07-01；该动作不改变订单状态） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.handover(..)) && args(user, id, request)", returning = "handover")
    public void afterHandover(String user, String id, HandoverRequest request, Object handover)
    {
        if (!(handover instanceof HandoverRecord record))
            return;
        // HandoverRecord 只有 orderId，接收人要按订单取买家，因此这里再读一次订单快照
        OrderTicket order = orders.findById(record.getOrderId()).orElse(null);
        if (order == null)
            return;
        publish(NotificationTemplates.handoverRecorded(order, itemTitle(order.getItemId()),
                record.getActualDeliveryTime(), record.getDeliveryPlace()));
    }

    /** 卖家登记线下已收款 → 通知买家（FR-06-09，仅记录事实） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.markPaid(..)) && args(user, id)", returning = "order")
    public void afterMarkPaid(String user, String id, Object order)
    {
        if (order instanceof OrderTicket paid)
            publish(NotificationTemplates.paidDeclared(paid, itemTitle(paid.getItemId())));
    }

    /** 买家确认收货 → 通知买卖双方（SMO-01-ST-19 / SMI-01-ST-09） */
    @AfterReturning(pointcut = "execution(* com.campus.trade.service.OrderService.complete(..)) && args(user, id)", returning = "order")
    public void afterOrderComplete(String user, String id, Object order)
    {
        if (!(order instanceof OrderTicket completed))
            return;
        String title = itemTitle(completed.getItemId());
        publish(NotificationTemplates.orderCompleted(completed, title, completed.getBuyerId()));
        publish(NotificationTemplates.orderCompleted(completed, title, completed.getSellerId()));
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    private void publish(NotificationDraft draft)
    {
        try
        {
            publisher.publishEvent(draft);
        }
        catch (RuntimeException ex)
        {
            // 通知采集绝不能因为自身失败而影响已经成功的业务动作（TR-02）
            log.warn("通知事件采集失败（不影响业务）：eventType={} error={}", draft.eventType(), ex.getMessage());
        }
    }

    private String itemTitle(String itemId)
    {
        return items.findById(itemId).map(Item::getTitle).orElse("商品");
    }
}
