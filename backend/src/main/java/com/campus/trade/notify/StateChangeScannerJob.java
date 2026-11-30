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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** 按当前状态补采通知，使用与实时采集一致的流转编号与去重键。 */
@Component
public class StateChangeScannerJob
{
    /** 任务名（留痕与防重入用） */
    public static final String TASK_NAME = "STATE_CHANGE_SCAN";

    private final ItemRepository items;
    private final OrderRepository orders;
    private final ReportRepository reports;
    private final OutboxWriter writer;
    private final TransitionNotices transitions;
    private final ScheduledTaskGuard guard;
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;

    /** 单次扫描的业务对象上限：每个状态最多处理 N 条，避免一次任务长时间占用 */
    @Value("${campus.notify.scan-limit:300}")
    private int scanLimit = 300;

    /** 需要扫描的商品状态（DRAFT 无需通知；RESERVED/SOLD 由订单事件覆盖，避免同义重复） */
    private static final List<ItemStatus> SCANNED_ITEM_STATUSES =
            List.of(ItemStatus.PENDING_REVIEW, ItemStatus.LISTED, ItemStatus.REJECTED, ItemStatus.DELISTED, ItemStatus.FROZEN);

    /** 需要扫描的订单状态 */
    private static final List<OrderStatus> SCANNED_ORDER_STATUSES =
            List.of(OrderStatus.PENDING_SELLER_CONFIRM, OrderStatus.PENDING_HANDOVER, OrderStatus.COMPLETED, OrderStatus.CANCELLED);

    /** EFFECTIVE 同时兼容历史版本直接生效的举报记录。 */
    private static final List<ReportStatus> SCANNED_REPORT_STATUSES =
            List.of(ReportStatus.PENDING, ReportStatus.DISMISSED, ReportStatus.SANCTIONED, ReportStatus.EFFECTIVE);

    public StateChangeScannerJob(ItemRepository items, OrderRepository orders, ReportRepository reports,
                                 OutboxWriter writer, ScheduledTaskGuard guard, TransitionNotices transitions,
                                 JdbcTemplate db, TransactionTemplate transaction)
    {
        this.db = db;
        this.transaction = transaction;
        this.transitions = transitions;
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
        int scannedItems = 0;
        int scannedOrders = 0;
        int scannedReports = 0;
        int created = 0;
        for (ItemStatus status : SCANNED_ITEM_STATUSES) {
            Batch batch = scanPage("ITEM", status,
                    (id, limit) -> items.findByStatusAndIdGreaterThanOrderById(status, id, limit),
                    Item::getId, item -> writeAll(transitions.item(item, status)));
            scannedItems += batch.scanned();
            created += batch.created();
        }
        for (OrderStatus status : SCANNED_ORDER_STATUSES) {
            Batch batch = scanPage("ORDER", status,
                    (id, limit) -> orders.findByStatusAndIdGreaterThanOrderById(status, id, limit),
                    OrderTicket::getId, this::scanOrder);
            scannedOrders += batch.scanned();
            created += batch.created();
        }
        for (ReportStatus status : SCANNED_REPORT_STATUSES) {
            Batch batch = scanPage("REPORT", status,
                    (id, limit) -> reports.findByStatusAndIdGreaterThanOrderById(status, id, limit),
                    ReportTicket::getId, report -> writeAll(transitions.report(report, status)));
            scannedReports += batch.scanned();
            created += batch.created();
        }
        return new ScanReport(scannedItems, scannedOrders, scannedReports, created);
    }

    private record Batch(int scanned, int created) {}

    /** 每个状态独立循环；分页事件和游标一起提交，同一状态的并发补扫串行处理。 */
    private <T> Batch scanPage(String type, Enum<?> status, BiFunction<String, Pageable, List<T>> fetch,
                               Function<T, String> id, ToIntFunction<T> emit) {
        if (scanLimit <= 0) return new Batch(0, 0);
        return transaction.execute(tx -> {
            String key = type + "/" + status.name();
            db.update("insert into notification_scan_cursor (scan_key, last_id) values (?, '') on conflict do nothing", key);
            String after = db.queryForObject("select last_id from notification_scan_cursor where scan_key = ? for update",
                    String.class, key);
            List<T> rows = fetch.apply(after, PageRequest.of(0, scanLimit));
            int created = rows.stream().mapToInt(emit).sum();
            String next = rows.size() == scanLimit ? id.apply(rows.get(rows.size() - 1)) : "";
            if (!next.equals(after)) {
                db.update("update notification_scan_cursor set last_id = ? where scan_key = ?", next, key);
            }
            return new Batch(rows.size(), created);
        });
    }

    private int writeAll(List<NotificationDraft> drafts) {
        return drafts.stream().mapToInt(this::write).sum();
    }

    private int scanOrder(OrderTicket order)
    {
        // 早期导入的订单可能缺少交易方，无法核对收件人。继续扫描其他订单。
        if (order.getBuyerId() == null || order.getSellerId() == null || order.getItemId() == null) {
            return 0;
        }
        String title = itemTitle(order.getItemId());
        OrderStatus status = order.getStatus();
        if (status == null)
            return 0;
        int created = 0;
        switch (status)
        {
            case PENDING_SELLER_CONFIRM -> created += write(NotificationTemplates.orderCreated(order, title));
            case PENDING_HANDOVER -> created += write(NotificationTemplates.orderAccepted(order, title));
            case COMPLETED -> created += writeAll(transitions.completed(order));
            case CANCELLED -> created += writeAll(transitions.cancelled(order, title));
        }
        return created;
    }

    private int write(NotificationDraft draft)
    {
        return writer.writeInTransaction(draft) ? 1 : 0;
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
