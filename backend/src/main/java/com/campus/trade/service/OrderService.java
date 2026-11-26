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
    private final StateHistory history;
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
        var titles = new HashMap<String, String>();
        items.findAllById(result.stream().map(OrderTicket::getItemId).distinct().toList())
                .forEach(item -> titles.put(item.getId(), item.getTitle()));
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
            order.setItemTitle(titles.get(order.getItemId()));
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
                if (seller && order.getHandover() == null) result.add("HANDOVER");
                if (!seller && order.getHandover() != null) result.add("COMPLETE");
            }
            case COMPLETED -> {
                if (!order.isAlreadyReviewed() && reviewOpen(order, now)) result.add("REVIEW");
            }
            default -> {}
        }
        if (seller && !order.isPaidOffline() && order.getStatus() != OrderStatus.CANCELLED)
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
        LocalDateTime now = LocalDateTime.now();
        if (orders.cancelPending(order.getId(), reason, now, false, now) != 1)
            throw BusinessError.conflict("订单已不在待卖家确认状态");
        releaseItem(order, user, reason);
        return get(order.getId());
    }

    private void releaseItem(OrderTicket order, String actor, String reason) {
        if (items.transition(order.getItemId(), ItemStatus.RESERVED, ItemStatus.LISTED) != 1)
            throw BusinessError.conflict("商品已不在预订状态");
        history.record(
                "ORDER", order.getId(), "PENDING_SELLER_CONFIRM", "CANCELLED", actor, reason);
        history.record("ITEM", order.getItemId(), "RESERVED", "LISTED", actor, reason);
    }

    /** 每条候选订单使用独立短事务；条件更新在竞争写入后重新检查状态及截止时间。 */
    public int cancelExpired() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime deadline = now.minusHours(timeoutHours);
        int cancelled = 0;
        for (String id : orders.expiredIds(deadline)) {
            try {
                Boolean changed =
                        expiryTransaction.execute(status -> cancelExpired(id, now, deadline));
                if (Boolean.TRUE.equals(changed)) cancelled++;
            } catch (BusinessError conflict) {
                // 独立事务已经回滚，库存冲突交给人工核对，其余到期订单继续处理。
                log.warn("订单 {} 超时取消未完成，原因 {}", id, conflict.getMessage());
            }
        }
        return cancelled;
    }

    private boolean cancelExpired(String id, LocalDateTime now, LocalDateTime deadline) {
        String reason = "卖家确认超时（" + timeoutHours + "小时）";
        if (orders.cancelPending(id, reason, now, true, deadline) == 0) return false;
        releaseItem(get(id), "SYSTEM", reason);
        return true;
    }

    @Transactional
    public HandoverRecord handover(String user, String id, HandoverRequest request) {
        OrderTicket order = get(id);
        requireSeller(user, order);
        if (order.getStatus() != OrderStatus.PENDING_HANDOVER
                || handovers.findByOrderId(id).isPresent())
            throw BusinessError.conflict("订单当前无法登记交付");
        var method =
                request.deliveryMethod() == null
                        ? order.getDeliveryMethod()
                        : request.deliveryMethod();
        HandoverRecord record =
                handovers.saveAndFlush(
                        new HandoverRecord(
                                id, request.actualDeliveryTime(), request.deliveryPlace(), method));
        evidence.attach(id, request.evidenceIds());
        return record;
    }

    @Transactional
    public OrderTicket markPaid(String user, String id) {
        OrderTicket order = get(id);
        requireSeller(user, order);
        if (orders.markPaid(id) == 1) {
            history.record("OFFLINE_PAYMENT", id, null, "RECORDED", user, "卖家登记线下已收款");
        } else if (get(id).getStatus() == OrderStatus.CANCELLED) {
            throw BusinessError.rule("已取消订单不能登记线下收款");
        }
        return get(id);
    }

    @Transactional
    public OrderTicket complete(String user, String id) {
        OrderTicket order = get(id);
        if (!user.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可确认收货");
        if (orders.complete(id, LocalDateTime.now()) == 0) {
            OrderTicket current = get(id);
            if (current.getStatus() == OrderStatus.COMPLETED) return current;
            throw BusinessError.conflict("当前订单无法确认收货");
        }
        if (items.transition(order.getItemId(), ItemStatus.RESERVED, ItemStatus.SOLD) != 1)
            throw BusinessError.conflict("商品已不在预订状态");
        HandoverRecord delivery =
                handovers.findByOrderId(id).orElseThrow(() -> BusinessError.conflict("卖家尚未登记交付"));
        delivery.setBuyerConfirmed(true);
        history.record("ITEM", order.getItemId(), "RESERVED", "SOLD", user, "买家确认收货");
        history.record("ORDER", id, "PENDING_HANDOVER", "COMPLETED", user, "买家确认收货");
        return get(id);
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
