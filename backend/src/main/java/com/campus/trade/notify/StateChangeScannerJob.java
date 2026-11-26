package com.campus.trade.notify;

import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;
import com.campus.trade.domain.OrderStatus;
import com.campus.trade.domain.OrderTicket;
import com.campus.trade.domain.ReportStatus;
import com.campus.trade.domain.ReportTicket;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.repo.ReportRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 状态变化扫描补偿任务（EX-06「定时任务失败 → 补偿重跑、幂等」；ADR-08）。
 *
 * <p>作用有两个，都服务于“通知全链路不漏”：</p>
 * <ol>
 *   <li><b>补偿</b>：若某次实时采集（{@link NotificationEventTap}）因进程重启、事件写库失败等原因丢掉，
 *       扫描会把当前状态应产生的通知补采一次；</li>
 *   <li><b>覆盖定时任务触发的转换</b>：例如订单超时自动取消（SMO-01-ST-18）由 S3 的
 *       {@code OrderMaintenanceJob} 直接改库、没有业务方法入口，扫描负责把它变成通知。</li>
 * </ol>
 *
 * <p>幂等：每条事件都用固定去重键（事件类型 + 业务对象 + 接收人 [+ 状态指纹]），
 * 因此扫描重复执行、扫描与实时采集同时发生，都只会有一条事件、一条站内信。</p>
 *
 * <p>已知边界（写入覆盖矩阵与实现说明）：扫描只能看到“当前状态”，
 * 若某次状态变化发生在两次扫描之间且已被下一次状态覆盖，中间那条通知不会补出来。
 * 这正是架构要求“业务事务内写 outbox”的原因；S1~S4 合并后应把采集点改为事务内写入，
 * 扫描仅作为兜底保留。</p>
 */
@Component
public class StateChangeScannerJob
{
    /** 任务名（留痕与防重入用） */
    public static final String TASK_NAME = "STATE_CHANGE_SCAN";

    private final ItemRepository items;
    private final OrderRepository orders;
    private final ReportRepository reports;
    private final OutboxWriter writer;
    private final ScheduledTaskGuard guard;

    /** 单次扫描的业务对象上限：每个状态最多处理 N 条，避免一次任务长时间占用 */
    @Value("${campus.notify.scan-limit:300}")
    private int scanLimit = 300;

    /** 需要扫描的商品状态（DRAFT 无需通知；RESERVED/SOLD 由订单事件覆盖，避免同义重复） */
    private static final List<ItemStatus> SCANNED_ITEM_STATUSES =
            List.of(ItemStatus.PENDING_REVIEW, ItemStatus.LISTED, ItemStatus.REJECTED, ItemStatus.DELISTED, ItemStatus.FROZEN);

    /** 需要扫描的订单状态 */
    private static final List<OrderStatus> SCANNED_ORDER_STATUSES =
            List.of(OrderStatus.PENDING_SELLER_CONFIRM, OrderStatus.PENDING_HANDOVER, OrderStatus.COMPLETED, OrderStatus.CANCELLED);

    /**
     * 需要扫描的举报单状态。
     *
     * <p>举报单的通知没有业务方法入口（`ReportController.create` 只落库、`AdminController.resolve` 只改状态），
     * 因此 SMRP-01-ST-26 / ST-29 / ST-30 三条转换统一由本扫描器补偿采集：
     * PENDING → 通知被举报人（不披露举报人）；DISMISSED → 双方各一条；EFFECTIVE → 通知被处置人。</p>
     */
    private static final List<ReportStatus> SCANNED_REPORT_STATUSES =
            List.of(ReportStatus.PENDING, ReportStatus.DISMISSED, ReportStatus.EFFECTIVE);

    public StateChangeScannerJob(ItemRepository items, OrderRepository orders, ReportRepository reports,
                                 OutboxWriter writer, ScheduledTaskGuard guard)
    {
        this.items = items;
        this.orders = orders;
        this.reports = reports;
        this.writer = writer;
        this.guard = guard;
    }

    /** 定时入口 */
    @Scheduled(fixedDelayString = "${campus.notify.scan-interval-ms:15000}",
            initialDelayString = "${campus.notify.scan-initial-delay-ms:15000}")
    public void scan()
    {
        runScan(LocalDateTime.now());
    }

    /** 可被管理端/测试直接调用的一次扫描 */
    public ScheduledTaskGuard.TaskOutcome<ScanReport> runScan(LocalDateTime reference)
    {
        LocalDateTime at = reference == null ? LocalDateTime.now() : reference;
        return guard.run(TASK_NAME, runKey(at), this::scanOnce);
    }

    /**
     * 扫描一次：把商品与订单的“当前状态”翻译成应产生的通知事件，写入 outbox（自动去重）。
     *
     * @return 本次扫描与新增事件数
     */
    public ScanReport scanOnce()
    {
        // 按“状态”而不是“创建时间”取候选：状态变化与创建时间无关，
        // 若只扫最近创建的对象，一周年才改状态的订单会被漏掉（本分支曾因此漏采过一次，见验收记录）。
        // 每个状态各取最多 scanLimit 条，且都用状态索引过滤，不做全表扫描。
        int scannedItems = 0;
        int scannedOrders = 0;
        int scannedReports = 0;
        int created = 0;
        for (ItemStatus status : SCANNED_ITEM_STATUSES)
        {
            List<Item> rows = items.findByStatusOrderByCreatedAtDesc(status);
            if (rows.size() > scanLimit)
                rows = rows.subList(0, scanLimit);
            scannedItems += rows.size();
            for (Item item : rows)
                created += scanItem(item);
        }
        for (OrderStatus status : SCANNED_ORDER_STATUSES)
        {
            // 说明：OrderRepository 是 S3 正在维护的共享文件，这里不改它；
            // 复用既有的“按状态 + 创建时间上界”查询，上界取明天即等价于该状态的全部订单，且走索引。
            List<OrderTicket> rows = orders.findByStatusAndCreatedAtBefore(status, LocalDateTime.now().plusDays(1));
            if (rows.size() > scanLimit)
                rows = rows.subList(0, scanLimit);
            scannedOrders += rows.size();
            for (OrderTicket order : rows)
                created += scanOrder(order);
        }
        for (ReportStatus status : SCANNED_REPORT_STATUSES)
        {
            List<ReportTicket> rows = reports.findByStatusOrderByCreatedAtDesc(status);
            if (rows.size() > scanLimit)
                rows = rows.subList(0, scanLimit);
            scannedReports += rows.size();
            for (ReportTicket report : rows)
                created += scanReport(report);
        }
        return new ScanReport(scannedItems, scannedOrders, scannedReports, created);
    }

    /** 商品：只有“商品生命周期”类的转换在这里补采；下单/成交类通知由订单事件统一发出，避免同义重复 */
    private int scanItem(Item item)
    {
        ItemStatus status = item.getStatus();
        if (status == null || item.getSellerId() == null)
            return 0;
        NotificationDraft draft = switch (status)
        {
            case PENDING_REVIEW -> NotificationTemplates.itemSubmitted(item, "SMI-01-ST-02");
            case LISTED -> NotificationTemplates.itemApproved(item);
            case REJECTED -> NotificationTemplates.itemRejected(item);
            case DELISTED -> NotificationTemplates.itemDelisted(item);
            case FROZEN -> NotificationTemplates.itemFrozen(item);
            // DRAFT 无需通知；RESERVED/SOLD 由订单事件（ORDER_CREATED/ORDER_COMPLETED）覆盖，避免重复推送
            case DRAFT, RESERVED, SOLD -> null;
        };
        return draft == null ? 0 : (writer.write(draft) ? 1 : 0);
    }

    /**
     * 订单：按当前状态补齐通知。
     *
     * <p>取消类通知要发给“另一方”，扫描时无法知道是谁取消的，因此按取消原因文本区分：
     * 含 “buyer” 主要由买家取消、含 “seller rejection/timeout” 主要由卖家或定时器触发；
     * 无法判定时给双方都发（宁可多一条，也不漏，且仍受去重键约束）。</p>
     */
    private int scanOrder(OrderTicket order)
    {
        String title = itemTitle(order.getItemId());
        OrderStatus status = order.getStatus();
        if (status == null)
            return 0;
        int created = 0;
        switch (status)
        {
            case PENDING_SELLER_CONFIRM -> created += write(NotificationTemplates.orderCreated(order, title));
            case PENDING_HANDOVER -> created += write(NotificationTemplates.orderAccepted(order, title));
            case COMPLETED ->
            {
                created += write(NotificationTemplates.orderCompleted(order, title, order.getBuyerId()));
                created += write(NotificationTemplates.orderCompleted(order, title, order.getSellerId()));
            }
            case CANCELLED ->
            {
                String reason = order.getCancelReason() == null ? "" : order.getCancelReason();
                boolean timeout = reason.contains("timeout");
                boolean byBuyer = !timeout && reason.contains("buyer");
                boolean bySeller = !timeout && reason.contains("seller");
                // 转换编号按能判定的执行者标注：买家取消 ST-16、卖家拒绝 ST-17、定时器超时 ST-18
                String code = timeout ? "SMO-01-ST-18" : byBuyer ? "SMO-01-ST-16" : bySeller ? "SMO-01-ST-17" : "SMO-01-ST-18";
                if (byBuyer && !bySeller)
                    created += write(NotificationTemplates.orderCancelled(order, title, order.getSellerId(), reason, code));
                else if (bySeller && !byBuyer)
                    created += write(NotificationTemplates.orderCancelled(order, title, order.getBuyerId(), reason, code));
                else
                {
                    // 超时自动取消（SMO-01-ST-18）或原因不明：双方都要收到
                    created += write(NotificationTemplates.orderCancelled(order, title, order.getBuyerId(), reason, code));
                    created += write(NotificationTemplates.orderCancelled(order, title, order.getSellerId(), reason, code));
                }
            }
        }
        return created;
    }

    /**
     * 举报单：SMRP-01-ST-26 / ST-29 / ST-30 三条转换在此采集。
     *
     * <p>接收人解析：举报用户时是 {@code reportedUserId}；举报商品时是商品的卖家。
     * <b>隐私红线</b>：通知里不出现举报人 id、昵称、学号与举报时间（Q-21、DD-20、D-03）。</p>
     */
    private int scanReport(ReportTicket report)
    {
        String reportedUserId = resolveReportedUserId(report);
        if (reportedUserId == null)
            return 0;
        // 自己举报自己：不发通知（也不该有这种数据）
        if (reportedUserId.equals(report.getReporterId()))
            return 0;
        String target = reportTargetText(report);
        int created = 0;
        switch (report.getStatus())
        {
            case PENDING -> created += write(NotificationTemplates.reportSubmitted(report, target, reportedUserId));
            case DISMISSED ->
            {
                created += write(NotificationTemplates.reportDismissedForReported(report, target, reportedUserId));
                if (report.getReporterId() != null && !report.getReporterId().isBlank())
                    created += write(NotificationTemplates.reportDismissedForReporter(report, target, report.getReporterId()));
            }
            case EFFECTIVE -> created += write(NotificationTemplates.reportSanctioned(report, target, reportedUserId));
        }
        return created;
    }

    /** 解析“被举报人”：举报用户取其 id，举报商品取商品卖家 id */
    private String resolveReportedUserId(ReportTicket report)
    {
        if (report.getReportedUserId() != null && !report.getReportedUserId().isBlank())
            return report.getReportedUserId();
        if (report.getReportedItemId() != null && !report.getReportedItemId().isBlank())
            return items.findById(report.getReportedItemId()).map(Item::getSellerId).orElse(null);
        return null;
    }

    /** 举报对象的中性描述（只用商品名，不出现举报人信息） */
    private String reportTargetText(ReportTicket report)
    {
        if (report.getReportedItemId() != null && !report.getReportedItemId().isBlank())
            return "商品《" + itemTitle(report.getReportedItemId()) + "》";
        return "你的账号";
    }

    private int write(NotificationDraft draft)
    {
        return writer.write(draft) ? 1 : 0;
    }

    private String itemTitle(String itemId)
    {
        return items.findById(itemId).map(Item::getTitle).orElse("商品");
    }

    /** 工作单元 = 秒级时间窗（同一秒内的重复触发即重复执行） */
    static String runKey(LocalDateTime time)
    {
        return "w" + time.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    }

    /**
     * 一次扫描的结果。
     *
     * @param scannedItems   扫描到的商品数
     * @param scannedOrders  扫描到的订单数
     * @param createdEvents  本次新写入 outbox 的事件数（重复的会被去重，不计入）
     */
    public record ScanReport(int scannedItems, int scannedOrders, int scannedReports, int createdEvents)
    {
        @Override
        public String toString()
        {
            return "扫描商品 " + scannedItems + " 件、订单 " + scannedOrders + " 笔、举报单 " + scannedReports
                    + " 条，新增通知事件 " + createdEvents + " 条";
        }
    }
}
