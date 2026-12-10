package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class OrderService {
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(OrderService.class);
    private static final Set<OrderStatus> PAYMENT_RECORDABLE = EnumSet.of(
            OrderStatus.PENDING_SELLER_CONFIRM, OrderStatus.PENDING_HANDOVER, OrderStatus.COMPLETED);
    private final StateHistory history;
    private final RestorationService restoration;
    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final ItemRepository items;
    private final OrderRepository orders;
    private final HandoverRepository handovers;
    private final ReviewRepository reviews;
    private final UserRepository users;
    private final HandoverEvidence evidence;
    private final TransactionTemplate expiryTransaction;
    private final long reviewDays;
    private final long timeoutHours;

    public OrderService(
            ItemRepository items,
            OrderRepository orders,
            HandoverRepository handovers,
            StateHistory history,
            RestorationService restoration,
            org.springframework.jdbc.core.JdbcTemplate db,
            ReviewRepository reviews,
            UserRepository users,
            HandoverEvidence evidence,
            PlatformTransactionManager transactions,
            @Value("${review.window-days:7}") long reviewDays,
            @Value("${order.confirm-timeout-hours:24}") long timeoutHours) {
        this.items = items;
        this.orders = orders;
        this.handovers = handovers;
        this.history = history;
        this.restoration = restoration;
        this.db = db;
        this.reviews = reviews;
        this.users = users;
        this.evidence = evidence;
        this.reviewDays = reviewDays;
        this.timeoutHours = timeoutHours;
        this.expiryTransaction = new TransactionTemplate(transactions);
        this.expiryTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public OrderTicket create(String buyer, OrderRequest request) {
        String id = request.itemId();
        if (items.transition(id, ItemStatus.LISTED, ItemStatus.RESERVED) == 0) {
            if (!items.existsById(id)) throw BusinessError.missing("商品不存在");
            throw BusinessError.conflict("该商品当前不可预订");
        }
        // 在占用成功后读取成交快照，避免并发编辑导致旧价格或旧交付方式进入订单。
        Item item = items.findById(id).orElseThrow();
        if (item.getSellerId().equals(buyer)) throw BusinessError.rule("不能购买本人发布的商品");
        OrderTicket order = new OrderTicket();
        order.setItemId(id);
        order.setBuyerId(buyer);
        order.setSellerId(item.getSellerId());
        order.setPrice(item.getPrice());
        order.setRemark(request.remark());
        order.setDeliveryMethod(item.getDeliveryMethod());
        order.setAgreedDeliveryTime(request.agreedDeliveryTime());
        order.setAgreedDeliveryPlace(request.agreedDeliveryPlace());
        order = orders.saveAndFlush(order);
        order.setItemTitle(item.getTitle());
        history.record("ITEM", id, "LISTED", "RESERVED", buyer, "买家预订");
        history.record("ORDER", order.getId(), null, order.getStatus().name(), buyer, "买家下单");
        return order;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<OrderTicket> list(String user) {
        List<OrderTicket> result = orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(user, user);
        if (result.isEmpty()) return result;
        var itemDetails = new HashMap<String, Item>();
        items.findAllById(result.stream().map(OrderTicket::getItemId).distinct().toList())
                .forEach(item -> itemDetails.put(item.getId(), item));
        var participantIds = new HashSet<String>();
        var byId = new HashMap<String, OrderTicket>();
        for (OrderTicket order : result) {
            participantIds.add(order.getBuyerId());
            participantIds.add(order.getSellerId());
            byId.put(order.getId(), order);
        }
        var participants = users.publicProfiles(participantIds);
        handovers
                .findByOrderIdIn(byId.keySet())
                .forEach(h -> byId.get(h.getOrderId()).setHandover(h));
        for (Review review : reviews.findByOrderIdIn(List.copyOf(byId.keySet()))) {
            OrderTicket order = byId.get(review.getOrderId());
            var summary = OrderTicket.ReviewSummary.from(review);
            if (user.equals(review.getReviewerId())) {
                order.setAlreadyReviewed(true);
                order.setMyReview(summary);
            } else {
                order.setCounterpartyReview(summary);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        for (OrderTicket order : result) {
            Item item = itemDetails.get(order.getItemId());
            if (item != null) {
                order.setAwaitingPhysicalReturn(order.getId().equals(item.getReturnHoldOrderId()));
                order.setItemTitle(item.getTitle());
                order.setItemFrozen(item.getStatus() == ItemStatus.FROZEN);
            }
            var buyer = participants.get(order.getBuyerId());
            var seller = participants.get(order.getSellerId());
            if (buyer != null) order.setBuyerNickname(buyer.getNickname());
            if (seller != null) order.setSellerNickname(seller.getNickname());
            if (order.getCompletedAt() != null)
                order.setReviewDeadline(order.getCompletedAt().plusDays(reviewDays));
            order.setAllowedActions(actions(order, user.equals(order.getSellerId()), now));
        }
        return result;
    }

    private List<String> actions(OrderTicket order, boolean seller, LocalDateTime now) {
        List<String> result = new ArrayList<>();
        switch (order.getStatus()) {
            case PENDING_SELLER_CONFIRM ->
                    result.addAll(seller ? List.of("ACCEPT", "REJECT") : List.of("CANCEL"));
            case PENDING_HANDOVER -> {
                if (seller && order.getHandover() == null && order.getTerminationRequester() == null) result.add("HANDOVER");
                if (!seller && order.getHandover() != null) {
                    if (!order.isManualReview() && !order.isItemFrozen()) result.add("COMPLETE");
                    result.add("RETURN");
                }
                if (order.getTerminationRequester() == null) result.add("TERMINATE");
                else if (!order.getTerminationRequester().equals(seller ? order.getSellerId() : order.getBuyerId()))
                    result.add("AGREE_TERMINATION");
                else result.add("WITHDRAW_TERMINATION");
            }
            case RETURNING -> { if (seller) result.addAll(List.of("ACCEPT_RETURN", "REFUSE_RETURN")); }
            case CANCELLED -> { if (seller && order.isAwaitingPhysicalReturn()) result.add("RECEIVE_RETURN"); }
            case COMPLETED -> {
                if (!order.isAlreadyReviewed() && reviewOpen(order, now)) result.add("REVIEW");
            }
            default -> {}
        }
        if (seller && !order.isPaidOffline() && canRecordPayment(order))
            result.add("MARK_PAID");
        return result;
    }

    @Transactional
    public OrderTicket sellerConfirm(String user, String id) {
        return sellerConfirm(user, id, null);
    }

    @Transactional
    public OrderTicket sellerConfirm(String user, String id, AcceptOrderRequest proposal) {
        OrderTicket order = get(id);
        requireSeller(user, order);
        if (order.getStatus() != OrderStatus.PENDING_SELLER_CONFIRM) {
            throw BusinessError.conflict("订单已不在待卖家确认状态");
        }
        LocalDateTime time =
                proposal == null || proposal.agreedDeliveryTime() == null
                        ? order.getAgreedDeliveryTime()
                        : proposal.agreedDeliveryTime();
        String place =
                proposal == null || proposal.agreedDeliveryPlace() == null
                        ? order.getAgreedDeliveryPlace()
                        : proposal.agreedDeliveryPlace();
        if (time == null || place == null || place.isBlank()) {
            throw BusinessError.input("请确定交付时间和地点后再接受订单");
        }
        if (orders.accept(id, time, place) != 1) throw BusinessError.conflict("订单已不在待卖家确认状态");
        history.record("ORDER", id, "PENDING_SELLER_CONFIRM", "PENDING_HANDOVER", user, "卖家接受订单");
        return get(id);
    }

    @Transactional
    public OrderTicket reject(String user, String id, String reason) {
        OrderTicket order = get(id);
        requireSeller(user, order);
        if (reason == null || reason.isBlank()) throw BusinessError.input("请填写拒绝原因");
        return cancelPending(order, user, reason.trim());
    }

    @Transactional
    public OrderTicket cancel(String user, String id) {
        OrderTicket order = get(id);
        if (!user.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可取消待确认订单");
        return cancelPending(order, user, "买家取消订单");
    }

    private OrderTicket cancelPending(OrderTicket order, String user, String reason) {
        items.findByIdForUpdate(order.getItemId()).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        if (orders.cancelPending(order.getId(), reason, now, false, now) != 1)
            throw BusinessError.conflict("订单已不在待卖家确认状态");
        releaseItem(order, user, reason);
        return get(order.getId());
    }

    private void releaseItem(OrderTicket order, String actor, String reason) {
        restoration.releaseReservation(order.getItemId(), actor, reason);
        history.record(
                "ORDER", order.getId(), "PENDING_SELLER_CONFIRM", "CANCELLED", actor, reason);
    }

    /** 每条候选订单使用独立短事务；条件更新在竞争写入后重新检查状态及截止时间。 */
    public int cancelExpired() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime deadline = now.minusHours(timeoutHours);
        int cancelled = 0;
        for (String id : orders.expiredIds(deadline)) {
            try {
                Boolean changed =
                        expiryTransaction.execute(status -> cancelIfExpired(id, now));
                if (Boolean.TRUE.equals(changed)) cancelled++;
            } catch (BusinessError conflict) {
                // 独立事务已经回滚，库存冲突交给人工核对，其余到期订单继续处理。
                log.warn("订单 {} 超时取消未完成，原因 {}", id, conflict.getMessage());
            }
        }
        return cancelled;
    }

    /** 在本次事务内重查到期条件，只有抢到状态转换的连接才能释放商品。 */
    @Transactional
    public boolean cancelIfExpired(String id, LocalDateTime now) {
        LocalDateTime deadline = now.minusHours(timeoutHours);
        String reason = "卖家确认超时（" + timeoutHours + "小时）";
        var itemId = orders.itemIdOf(id);
        if (itemId.isEmpty()) return false;
        items.findByIdForUpdate(itemId.get()).orElseThrow();
        if (orders.cancelPending(id, reason, now, true, deadline) == 0) return false;
        releaseItem(get(id), "SYSTEM", reason);
        return true;
    }

    @Transactional
    public HandoverRecord handover(String user, String id, HandoverRequest request) {
        OrderTicket order = locked(id);
        requireSeller(user, order);
        if (order.getStatus() != OrderStatus.PENDING_HANDOVER
                || handovers.findByOrderId(id).isPresent())
            throw BusinessError.conflict("订单当前无法登记交付");
        if (order.getTerminationRequester() != null)
            throw BusinessError.conflict("正在协商取消订单，申请人撤回后才能登记交付");
        var method =
                request.deliveryMethod() == null
                        ? order.getDeliveryMethod()
                        : request.deliveryMethod();
        HandoverRecord record =
                handovers.saveAndFlush(
                        new HandoverRecord(
                                id, request.actualDeliveryTime(), request.deliveryPlace(), method));
        evidence.attach(id, request.evidenceIds());
        history.record("HANDOVER", id, null, "RECORDED", user, "卖家登记交付");
        return record;
    }

    private boolean canRecordPayment(OrderTicket order) {
        return PAYMENT_RECORDABLE.contains(order.getStatus())
                && !(order.getStatus() == OrderStatus.PENDING_HANDOVER && order.getTerminationRequester() != null);
    }

    @Transactional
    public OrderTicket markPaid(String user, String id) {
        OrderTicket order = locked(id);
        requireSeller(user, order);
        if (!canRecordPayment(order)) {
            if (order.getStatus() == OrderStatus.PENDING_HANDOVER)
                throw BusinessError.conflict("正在协商取消订单，暂时无法登记收款");
            throw BusinessError.rule("当前订单不能登记线下收款");
        }
        if (!order.isPaidOffline()) {
            order.setPaidOffline(true);
            history.record("OFFLINE_PAYMENT", id, null, "RECORDED", user, "卖家登记线下已收款");
        }
        return order;
    }

    @Transactional
    public OrderTicket complete(String user, String id) {
        OrderTicket order = locked(id);
        if (!user.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可确认收货");
        if (order.getStatus() == OrderStatus.COMPLETED) return order;
        requireState(order, OrderStatus.PENDING_HANDOVER);
        return finish(order, user, "买家确认收货", true);
    }

    private OrderTicket finish(OrderTicket order, String actor, String reason, boolean buyerConfirmed) {
        HandoverRecord delivery = handovers.findByOrderId(order.getId())
                .orElseThrow(() -> BusinessError.conflict("卖家尚未登记交付"));
        Item item = items.findByIdForUpdate(order.getItemId()).orElseThrow();
        if (item.getStatus() != ItemStatus.RESERVED) throw BusinessError.conflict("商品未预订或处于冻结中");
        if (buyerConfirmed && order.isManualReview())
            throw BusinessError.conflict("订单等待人工处理");
        if (buyerConfirmed) delivery.setBuyerConfirmed(true);
        item.setStatus(ItemStatus.SOLD);
        order.setCompletedAt(LocalDateTime.now());
        history.record("ITEM", item.getId(), "RESERVED", "SOLD", actor, reason);
        change(order, OrderStatus.COMPLETED, actor, reason);
        return order;
    }

    private OrderTicket locked(String id) {
        // 先读不可变的关联 ID，再依次锁商品和订单，避免与释放库存的事务反向等待。
        String itemId = orders.itemIdOf(id).orElseThrow(() -> BusinessError.missing("订单不存在"));
        items.findByIdForUpdate(itemId).orElseThrow();
        return orders.lockOrder(id).orElseThrow(() -> BusinessError.missing("订单不存在"));
    }

    private void requireState(OrderTicket order, OrderStatus expected) {
        if (order.getStatus() != expected) throw BusinessError.conflict("订单状态已变化，请刷新后重试");
    }

    private void change(OrderTicket order, OrderStatus next, String actor, String reason) {
        OrderStatus previous = order.getStatus();
        order.setStatus(next);
        orders.flush();
        history.record("ORDER", order.getId(), previous.name(), next.name(), actor, reason);
    }

    private void requireParty(OrderTicket order, String actor) {
        if (!actor.equals(order.getBuyerId()) && !actor.equals(order.getSellerId()))
            throw BusinessError.forbidden("只有交易双方可操作此订单");
    }

    @Transactional
    public OrderTicket termination(String actor, String id, String reason, boolean agree) {
        OrderTicket order = locked(id);
        requireParty(order, actor);
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (agree) {
            if (order.getTerminationRequester() == null) throw BusinessError.conflict("没有待同意的终止申请");
            if (actor.equals(order.getTerminationRequester())) throw BusinessError.forbidden("须由交易对方同意");
            cancelActive(order, actor, "双方同意终止交易");
        } else {
            if (order.getTerminationRequester() != null) throw BusinessError.conflict("已发起终止申请");
            order.setTerminationRequester(actor);
            order.setTerminationReason(reason);
            history.record("TERMINATION", id, null, "REQUESTED", actor, reason);
        }
        return order;
    }

    @Transactional
    public OrderTicket withdrawTermination(String actor, String id) {
        OrderTicket order = locked(id);
        requireParty(order, actor);
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (order.getTerminationRequester() == null) throw BusinessError.conflict("没有待撤回的取消申请");
        if (!actor.equals(order.getTerminationRequester())) throw BusinessError.forbidden("仅申请人可以撤回");
        order.setTerminationRequester(null);
        order.setTerminationReason(null);
        history.record("TERMINATION", id, "REQUESTED", "WITHDRAWN", actor, "申请人撤回取消申请");
        return order;
    }

    private void cancelActive(OrderTicket order, String actor, String reason) {
        if (handovers.findByOrderId(order.getId()).isPresent()) {
            Item item = items.findByIdForUpdate(order.getItemId()).orElseThrow();
            item.setReturnHoldOrderId(order.getId());
        }
        order.setCancelledAt(LocalDateTime.now());
        order.setCancelReason(reason);
        change(order, OrderStatus.CANCELLED, actor, reason);
        restoration.releaseReservation(order.getItemId(), actor, reason);
    }

    @Transactional
    public OrderTicket receiveReturn(String actor, String id) {
        OrderTicket order = locked(id);
        requireSeller(actor, order);
        requireState(order, OrderStatus.CANCELLED);
        Item item = items.findByIdForUpdate(order.getItemId()).orElseThrow();
        if (!id.equals(item.getReturnHoldOrderId())) throw BusinessError.conflict("没有待确认退回的商品");
        item.setReturnHoldOrderId(null);
        history.record("PHYSICAL_RETURN", id, null, "RECEIVED", actor, "卖家确认实物已退回");
        restoration.releaseReservation(item.getId(), actor, "实物已退回");
        return order;
    }

    @Transactional
    public OrderTicket requestReturn(String actor, String id, String reason) {
        OrderTicket order = locked(id);
        if (!actor.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可申请退货");
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (handovers.findByOrderId(id).isEmpty()) throw BusinessError.conflict("卖家尚未登记交付");
        db.update("INSERT INTO return_request(order_id,reason) VALUES (?,?)", id, reason);
        change(order, OrderStatus.RETURNING, actor, reason);
        return order;
    }

    @Transactional
    public OrderTicket respondReturn(String actor, String id, String reason, boolean accept) {
        OrderTicket order = locked(id);
        requireSeller(actor, order);
        requireState(order, OrderStatus.RETURNING);
        int updated = db.update("""
                UPDATE return_request SET seller_response=?, responded_at=CURRENT_TIMESTAMP
                WHERE order_id=? AND responded_at IS NULL
                """, reason, id);
        if (updated != 1) throw BusinessError.conflict("退货申请缺失或已处理");
        if (accept) cancelActive(order, actor, reason);
        else {
            db.update("INSERT INTO dispute_ticket(order_id) VALUES (?)", id);
            change(order, OrderStatus.DISPUTED, actor, reason);
        }
        return order;
    }

    @Transactional
    public OrderTicket decideDispute(String admin, String id, String reason, boolean uphold) {
        OrderTicket order = locked(id);
        requireState(order, OrderStatus.DISPUTED);
        int updated = db.update("""
                UPDATE dispute_ticket SET decision=?, reason=?, decided_by=?, decided_at=CURRENT_TIMESTAMP
                WHERE order_id=? AND decision IS NULL
                """, uphold ? "UPHOLD" : "REVOKE", reason, admin, id);
        if (updated != 1) throw BusinessError.conflict("纠纷工单缺失或已裁决");
        if (uphold) finish(order, admin, reason, false);
        else cancelActive(order, admin, reason);
        return order;
    }

    public record CaseView(String orderId, String itemTitle, String buyerReason, String sellerResponse,
            String decision, String reason, LocalDateTime openedAt) {}

    public List<CaseView> cases(String actor, String orderId) {
        if (orderId != null) requireParty(get(orderId), actor);
        String filter = orderId == null ? " WHERE d.order_id IS NOT NULL" : " WHERE r.order_id=?";
        return db.query("""
                SELECT r.order_id,i.title,r.reason,r.seller_response,d.decision,d.reason,d.opened_at
                FROM return_request r JOIN order_ticket o ON o.id=r.order_id JOIN item i ON i.id=o.item_id
                LEFT JOIN dispute_ticket d ON d.order_id=r.order_id
                """ + filter + " ORDER BY r.created_at DESC", (rs,n) -> new CaseView(rs.getString(1),rs.getString(2),
                rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getObject(7,LocalDateTime.class)),
                orderId == null ? new Object[0] : new Object[]{orderId});
    }

    @Transactional
    public Review review(String user, String id, ReviewRequest request) {
        OrderTicket order = get(id);
        if (!user.equals(order.getBuyerId()) && !user.equals(order.getSellerId()))
            throw BusinessError.forbidden("只有交易双方可评价");
        String target = user.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
        if (request.revieweeId() != null && !target.equals(request.revieweeId()))
            throw BusinessError.forbidden("评价对象须为交易对方");
        if (!reviewOpen(order, LocalDateTime.now())) throw BusinessError.conflict("订单尚未完成或评价期限已过");
        if (reviews.existsByOrderIdAndReviewerId(id, user))
            throw BusinessError.conflict("已提交过本单评价");
        Review review = new Review();
        review.setOrderId(id);
        review.setReviewerId(user);
        review.setRevieweeId(target);
        review.setRating(request.rating());
        review.setContent(request.content());
        review.setAnonymous(request.anonymous());
        return reviews.saveAndFlush(review);
    }

    private boolean reviewOpen(OrderTicket order, LocalDateTime now) {
        LocalDateTime completed = order.getCompletedAt();
        return order.getStatus() == OrderStatus.COMPLETED
                && completed != null
                && !now.isBefore(completed)
                && now.isBefore(completed.plusDays(reviewDays));
    }

    private void requireSeller(String user, OrderTicket order) {
        if (!user.equals(order.getSellerId())) throw BusinessError.forbidden("只有卖家可执行此操作");
    }

    public OrderTicket get(String id) {
        return orders.findById(id).orElseThrow(() -> BusinessError.missing("订单不存在"));
    }
}
