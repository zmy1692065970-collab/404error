package com.campus.trade.notify;

import com.campus.trade.domain.*;
import com.campus.trade.repo.HandoverRepository;
import com.campus.trade.repo.ItemRepository;
import com.campus.trade.repo.OrderRepository;
import com.campus.trade.repo.ReportRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/** 实时采集和扫描补偿共用业务流转的编号、接收人和去重键。 */
@Component
public class TransitionNotices {
    private final JdbcTemplate db;
    private final ItemRepository items;
    private final OrderRepository orders;
    private final ReportRepository reports;

    private final OutboxWriter writer;
    private final HandoverRepository handovers;

    TransitionNotices(JdbcTemplate db, ItemRepository items, OrderRepository orders, ReportRepository reports,
                      OutboxWriter writer, HandoverRepository handovers) {
        this.writer = writer;
        this.handovers = handovers;
        this.db = db;
        this.items = items;
        this.orders = orders;
        this.reports = reports;
    }

    /** 在记录业务流转的同一个事务中生成每位接收人的待投递事件。 */
    public void record(String type, String id, String next) {
        recorded(type, id, next).forEach(writer::writeInTransaction);
    }

    private record Change(long id, String previous, String actor, String reason) {}

    private Change latest(String type, String id, String next) {
        return db.query("""
                SELECT id, previous_state, actor_id, reason FROM state_transition_log
                WHERE entity_type = ? AND entity_id = ? AND next_state = ? ORDER BY id DESC LIMIT 1
                """, (r, n) -> new Change(r.getLong(1), r.getString(2), r.getString(3), r.getString(4)),
                type, id, next).stream().findFirst().orElse(null);
    }

    List<NotificationDraft> recorded(String type, String id, String next) {
        return switch (type) {
            case "ITEM" -> items.findById(id).map(i -> item(i, ItemStatus.valueOf(next))).orElse(List.of());
            case "REPORT" -> reports.findById(id).map(r -> report(r, ReportStatus.valueOf(next))).orElse(List.of());
            case "HANDOVER" -> orders.findById(id).flatMap(o -> handovers.findByOrderId(id).map(h -> List.of(
                    NotificationTemplates.handoverRecorded(o, title(o.getItemId()), h.getActualDeliveryTime(),
                            h.getDeliveryPlace())))).orElse(List.of());
            case "OFFLINE_PAYMENT" -> orders.findById(id).map(o -> List.of(
                    NotificationTemplates.paidDeclared(o, title(o.getItemId())))).orElse(List.of());
            case "TERMINATION", "PHYSICAL_RETURN" -> orders.findById(id).map(o -> {
                boolean proposal = "TERMINATION".equals(type);
                Change change = latest(type, id, next);
                String recipient = o.getBuyerId().equals(change.actor()) ? o.getSellerId() : o.getBuyerId();
                return List.of(orderNotice(o, recipient, type + "_" + next, null,
                        !proposal ? "卖家已确认实物退回" : "WITHDRAWN".equals(next)
                                ? "对方已撤回取消申请" : "对方提出了协商终止申请，请查看订单", Long.toString(change.id())));
            }).orElse(List.of());
            case "ORDER" -> switch (next) {
                case "PENDING_SELLER_CONFIRM" -> orders.findById(id).map(o -> List.of(
                        NotificationTemplates.orderCreated(o, title(o.getItemId())))).orElse(List.of());
                case "COMPLETED" -> orders.findById(id).map(this::completed).orElse(List.of());
                case "RETURNING" -> orders.findById(id).map(o -> List.of(orderNotice(o, o.getSellerId(),
                        "RETURN_REQUESTED", "SMO-01-ST-21", "买家提交了退货申请", null))).orElse(List.of());
                case "DISPUTED" -> orders.findById(id).map(o -> List.of(
                        orderNotice(o, o.getBuyerId(), "DISPUTE_OPENED", "SMO-01-ST-23", "订单已进入纠纷处理", null),
                        orderNotice(o, o.getSellerId(), "DISPUTE_OPENED", "SMO-01-ST-23", "订单已进入纠纷处理", null))).orElse(List.of());
                case "PENDING_HANDOVER" -> orders.findById(id).map(o -> List.of(
                        NotificationTemplates.orderAccepted(o, title(o.getItemId())))).orElse(List.of());
                case "CANCELLED" -> orders.findById(id).map(o -> cancelled(o, title(o.getItemId()))).orElse(List.of());
                default -> List.of();
            };
            default -> List.of();
        };
    }

    List<NotificationDraft> item(Item item, ItemStatus next) {
        if (item.getSellerId() == null) return List.of();
        Change change = latest("ITEM", item.getId(), next.name());
        String previous = change == null ? "" : String.valueOf(change.previous());
        NotificationDraft draft = switch (next) {
            case PENDING_REVIEW -> NotificationTemplates.itemSubmitted(item, switch (previous) {
                case "REJECTED" -> "SMI-01-ST-05";
                case "DELISTED" -> "SMI-01-ST-10";
                case "LISTED" -> null; // 价格变动重新送审，无独立 SMI 编号
                default -> "SMI-01-ST-02";
            });
            case LISTED -> change == null || "PENDING_REVIEW".equals(previous) ? NotificationTemplates.itemApproved(item) : null;
            case REJECTED -> NotificationTemplates.itemRejected(item);
            case DELISTED -> NotificationTemplates.itemDelisted(item);
            case FROZEN -> NotificationTemplates.itemFrozen(item);
            default -> null;
        };
        if (draft == null) return List.of();
        if (change == null) return List.of(draft);
        String code = next == ItemStatus.FROZEN && "RESERVED".equals(previous) ? "SMI-01-ST-12" : draft.transitionCode();
        return List.of(new NotificationDraft(NotificationDraft.key(draft.eventType(), item.getId(), item.getSellerId(),
                Long.toString(change.id())), draft.eventType(), code, draft.aggregateType(), item.getId(),
                item.getSellerId(), draft.title(), draft.content(), draft.payload()));
    }

    private NotificationDraft orderNotice(OrderTicket o, String recipient, String type, String code,
                                          String message, String fingerprint) {
        return new NotificationDraft(NotificationDraft.key(type, o.getId(), recipient, fingerprint), type, code,
                "ORDER", o.getId(), recipient, message, "商品《" + title(o.getItemId()) + "》。" + message + "。", null);
    }

    List<NotificationDraft> completed(OrderTicket order) {
        String title = title(order.getItemId());
        Change change = latest("ORDER", order.getId(), "COMPLETED");
        return List.of(order.getBuyerId(), order.getSellerId()).stream().map(recipient -> {
            if (change != null && "DISPUTED".equals(change.previous()))
                return orderNotice(order, recipient, "ORDER_COMPLETED", "SMO-01-ST-24", "管理员已裁定交易有效", null);
            return NotificationTemplates.orderCompleted(order, title, recipient);
        }).toList();
    }

    List<NotificationDraft> cancelled(OrderTicket order, String title) {
        Change change = latest("ORDER", order.getId(), "CANCELLED");
        String actor = change == null ? null : change.actor();
        String reason = change == null ? order.getCancelReason() : change.reason();
        if (change != null) {
            String code = switch (String.valueOf(change.previous())) {
                case "PENDING_HANDOVER" -> "SMO-01-ST-20";
                case "RETURNING" -> "SMO-01-ST-22";
                case "DISPUTED" -> "SMO-01-ST-25";
                default -> null;
            };
            if (code != null) return List.of(
                    NotificationTemplates.orderCancelled(order, title, order.getBuyerId(), reason, code),
                    NotificationTemplates.orderCancelled(order, title, order.getSellerId(), reason, code));
        }
        if (order.getBuyerId().equals(actor)) return List.of(NotificationTemplates.orderCancelled(order, title,
                order.getSellerId(), reason, "SMO-01-ST-16"));
        if (order.getSellerId().equals(actor)) return List.of(NotificationTemplates.orderCancelled(order, title,
                order.getBuyerId(), reason, "SMO-01-ST-17"));
        String code = "SYSTEM".equals(actor) ? "SMO-01-ST-18" : null;
        return List.of(NotificationTemplates.orderCancelled(order, title, order.getBuyerId(), reason, code),
                NotificationTemplates.orderCancelled(order, title, order.getSellerId(), reason, code));
    }

    List<NotificationDraft> report(ReportTicket report, ReportStatus next) {
        String recipient = report.getReportedUserId();
        String itemId = report.getReportedItemId();
        if ((recipient == null || recipient.isBlank()) && itemId != null)
            recipient = items.findById(itemId).map(Item::getSellerId).orElse(null);
        if (recipient == null || recipient.equals(report.getReporterId())) return List.of();
        String target = itemId == null ? "你的账号" : "商品《" + title(itemId) + "》";
        return switch (next) {
            case PENDING -> List.of(NotificationTemplates.reportSubmitted(report, target, recipient));
            case DISMISSED -> List.of(NotificationTemplates.reportDismissedForReported(report, target, recipient),
                    NotificationTemplates.reportDismissedForReporter(report, itemId == null ? "该账号" : target, report.getReporterId()));
            case SANCTIONED -> List.of(NotificationTemplates.reportSanctioned(report, target, recipient));
            // 旧版直接进入 EFFECTIVE。新版申诉撤销也会进入该状态，此时不能再发处置通知。
            case EFFECTIVE -> latest("REPORT", report.getId(), "EFFECTIVE") == null
                    ? List.of(NotificationTemplates.reportSanctioned(report, target, recipient)) : List.of();
            default -> List.of();
        };
    }

    private String title(String itemId) {
        return items.findById(itemId).map(Item::getTitle).orElse("商品");
    }
}
