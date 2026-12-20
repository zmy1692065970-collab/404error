package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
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
    private final com.campus.trade.notify.OutboxWriter notices;
    private final RestorationService restoration;
    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final ItemRepository items;
    private final OrderRepository orders;
    private final PriceOffers priceOffers;
    private final HandoverRepository handovers;
    private final ReviewRepository reviews;
    private final UserRepository users;
    private final HandoverEvidence evidence;
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();
    private final PasswordEncoder codeEncoder;
    private final TransactionTemplate expiryTransaction;
    private final long reviewDays;
    private final long timeoutHours;

    public OrderService(
            ItemRepository items,
            OrderRepository orders,
            PriceOffers priceOffers,
            HandoverRepository handovers,
            StateHistory history,
            com.campus.trade.notify.OutboxWriter notices,
            RestorationService restoration,
            org.springframework.jdbc.core.JdbcTemplate db,
            ReviewRepository reviews,
            UserRepository users,
            HandoverEvidence evidence,
            PasswordEncoder codeEncoder,
            PlatformTransactionManager transactions,
            @Value("${review.window-days:7}") long reviewDays,
            @Value("${order.confirm-timeout-hours:24}") long timeoutHours) {
        this.items = items;
        this.orders = orders;
        this.priceOffers = priceOffers;
        this.handovers = handovers;
        this.history = history;
        this.notices = notices;
        this.restoration = restoration;
        this.db = db;
        this.reviews = reviews;
        this.users = users;
        this.evidence = evidence;
        this.codeEncoder = codeEncoder;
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
        var price = priceOffers.checkoutPrice(item, buyer);
        if (request.expectedPrice() != null && request.expectedPrice().compareTo(price) != 0)
            throw BusinessError.conflict("成交价已变更，请刷新商品并重新确认");
        order.setPrice(price);
        order.setRemark(request.remark());
        order.setDeliveryMethod(item.getDeliveryMethod());
        if (request.agreedDeliveryTime() != null) requireFutureMeeting(request.agreedDeliveryTime());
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
        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db)
                .queryForList("SELECT order_id FROM return_request WHERE order_id IN (:ids)",
                        Map.of("ids", byId.keySet()), String.class)
                .forEach(id -> byId.get(id).setHasReturnRecord(true));
        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db)
                .queryForList("SELECT DISTINCT order_id FROM handover_evidence WHERE attached=true AND order_id IN (:ids)",
                        Map.of("ids", byId.keySet()), String.class)
                .forEach(id -> byId.get(id).setHasHandoverEvidence(true));
        loadTradeEvents(byId);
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
                order.setItemCategoryId(item.getCategoryId());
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

    private void loadTradeEvents(Map<String, OrderTicket> byId) {
        var query = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db);
        query.query("""
                SELECT id, entity_id, actor_id, created_at,
                       CASE WHEN entity_type='RESCHEDULE' THEN reason
                            WHEN entity_type='ORDER' AND next_state NOT IN ('PENDING_SELLER_CONFIRM','PENDING_HANDOVER')
                                 AND NOT (previous_state='PENDING_HANDOVER' AND next_state='CANCELLED' AND reason='双方同意终止交易')
                                 THEN reason END AS detail,
                       CASE entity_type WHEN 'OFFLINE_PAYMENT' THEN 'PAID'
                                        WHEN 'HANDOVER' THEN 'DELIVERED'
                                        WHEN 'PHYSICAL_RETURN' THEN 'RETURN_RECEIVED'
                                        WHEN 'ORDER' THEN CASE
                                            WHEN previous_state='RETURNING' AND next_state='CANCELLED' THEN 'RETURN_ACCEPTED'
                                            WHEN previous_state='DISPUTED' AND next_state='CANCELLED' THEN 'DISPUTE_REVOKED'
                                            WHEN previous_state='PENDING_HANDOVER' AND next_state='CANCELLED'
                                                 AND reason='双方同意终止交易' THEN 'AGREED'
                                            ELSE next_state END
                                        ELSE next_state END AS action
                FROM state_transition_log
                WHERE entity_id IN (:ids) AND (
                    entity_type = 'RESCHEDULE' OR
                    (entity_type = 'TERMINATION' AND next_state IN ('REQUESTED', 'WITHDRAWN')) OR
                    (entity_type = 'OFFLINE_PAYMENT' AND next_state = 'RECORDED') OR
                    entity_type IN ('ORDER','HANDOVER','PHYSICAL_RETURN'))
                ORDER BY id
                """, Map.of("ids", byId.keySet()), rs -> {
            var order = byId.get(rs.getString("entity_id"));
            order.getTradeEvents().add(new OrderTicket.TradeEvent(rs.getLong("id"),
                    rs.getString("action"), rs.getString("actor_id"),
                    rs.getObject("created_at", LocalDateTime.class), rs.getString("detail")));
        });
    }

    private List<String> actions(OrderTicket order, boolean seller, LocalDateTime now) {
        List<String> result = new ArrayList<>();
        switch (order.getStatus()) {
            case PENDING_SELLER_CONFIRM ->
                    result.addAll(seller ? List.of("ACCEPT", "REJECT") : List.of("CANCEL"));
            case PENDING_HANDOVER -> {
                if (order.getHandover() == null && order.getTerminationRequester() == null) {
                    if (!seller && order.getDeliveryMethod() == DeliveryMethod.IN_PERSON) result.add("HANDOVER_CODE");
                    var proposal = order.getReschedule();
                    if (proposal == null) result.add("RESCHEDULE");
                    else if (!proposal.getRequester().equals(seller ? order.getSellerId() : order.getBuyerId()))
                        result.addAll(List.of("ACCEPT_RESCHEDULE", "DECLINE_RESCHEDULE"));
                }
                if (seller && order.getHandover() == null && order.getTerminationRequester() == null) result.add("HANDOVER");
                if (order.getTerminationRequester() == null && !seller && order.getHandover() != null) {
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
        requireFutureMeeting(time);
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
    public void remindUpcomingHandovers(LocalDateTime now) {
        var until = now.plusMinutes(30);
        var ids = db.queryForList("""
                SELECT id FROM order_ticket o WHERE status='PENDING_HANDOVER' AND NOT delivery_reminder_sent
                  AND termination_requester IS NULL AND agreed_delivery_time > ? AND agreed_delivery_time <= ?
                  AND NOT EXISTS (SELECT 1 FROM handover_record h WHERE h.order_id=o.id)
                ORDER BY agreed_delivery_time, id
                """, String.class, now, until);
        for (var id : ids) {
            expiryTransaction.executeWithoutResult(tx -> {
                var order = locked(id);
                var time = order.getAgreedDeliveryTime();
                if (order.getStatus() != OrderStatus.PENDING_HANDOVER || order.isDeliveryReminderSent()
                        || order.getTerminationRequester() != null || time == null || !time.isAfter(now)
                        || time.isAfter(until) || handovers.findByOrderId(id).isPresent()) return;
                var item = items.findById(order.getItemId()).orElseThrow();
                String text = item.getTitle() + " · " + time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                        + " · " + Objects.toString(order.getAgreedDeliveryPlace(), "地点待定");
                String occurrence = UUID.randomUUID().toString();
                for (String recipient : List.of(order.getBuyerId(), order.getSellerId()))
                    notices.notifyOnce("HANDOVER_REMINDER", "ORDER", id, recipient, occurrence, "即将到约定交付时间", text);
                order.setDeliveryReminderSent(true);
            });
        }
    }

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

    public record HandoverCode(String code, LocalDateTime expiresAt) {}

    @Transactional
    public HandoverCode issueHandoverCode(String user, String id) {
        OrderTicket order = locked(id);
        if (!user.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可生成当面交付确认码");
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (order.getDeliveryMethod() != DeliveryMethod.IN_PERSON || order.getTerminationRequester() != null
                || handovers.findByOrderId(id).isPresent()) throw BusinessError.conflict("当前订单无法生成当面交付确认码");
        String code = String.format(Locale.ROOT, "%08d", RANDOM.nextInt(100_000_000));
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);
        order.setHandoverCodeHash(codeEncoder.encode(id + code));
        order.setHandoverCodeExpiry(expiresAt);
        order.setHandoverCodeAttempts(0);
        return new HandoverCode(code, expiresAt);
    }

    private static class WrongHandoverCode extends BusinessError {
        WrongHandoverCode() { super(400, "RULE_VIOLATION", "确认码错误，请向买家核对或请买家重新生成"); }
    }

    private void checkHandoverCode(OrderTicket order, String code) {
        if (order.getHandoverCodeHash() == null || !LocalDateTime.now().isBefore(order.getHandoverCodeExpiry()))
            throw BusinessError.conflict("请买家验货后生成新的确认码");
        if (code == null || !code.matches("[0-9]{8}")) throw BusinessError.input("请输入买家提供的 8 位确认码");
        if (!codeEncoder.matches(order.getId() + code, order.getHandoverCodeHash())) {
            order.setHandoverCodeAttempts(order.getHandoverCodeAttempts() + 1);
            if (order.getHandoverCodeAttempts() >= 5) order.invalidateHandoverCode();
            throw new WrongHandoverCode();
        }
    }

    // 错码只提交尝试次数。交付、凭证关联和正确确认码的核销仍在同一事务内回滚。
    @Transactional(noRollbackFor = WrongHandoverCode.class)
    public HandoverRecord handover(String user, String id, HandoverRequest request) {
        OrderTicket order = locked(id);
        requireSeller(user, order);
        if (order.getStatus() != OrderStatus.PENDING_HANDOVER
                || handovers.findByOrderId(id).isPresent())
            throw BusinessError.conflict("订单当前无法登记交付");
        if (order.getTerminationRequester() != null)
            throw BusinessError.conflict("正在协商取消订单，申请人撤回后才能登记交付");
        var method = order.getDeliveryMethod();
        if (request.deliveryMethod() != null && request.deliveryMethod() != method)
            throw BusinessError.input("请按订单约定的方式登记交付");
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime actual = request.actualDeliveryTime() == null ? now : request.actualDeliveryTime();
        if (actual.isAfter(now)) throw BusinessError.input("实际交付时间不能晚于当前时间");
        if (actual.isBefore(order.getCreatedAt())) throw BusinessError.input("实际交付时间不能早于下单时间");
        LocalDateTime acceptedAt = db.queryForObject("""
                SELECT MAX(created_at) FROM state_transition_log WHERE entity_id=? AND entity_type='ORDER'
                  AND previous_state='PENDING_SELLER_CONFIRM' AND next_state='PENDING_HANDOVER'
                """, LocalDateTime.class, id);
        if (acceptedAt != null && actual.isBefore(acceptedAt)) throw BusinessError.input("实际交付时间不能早于接单时间");
        if (method == DeliveryMethod.IN_PERSON) checkHandoverCode(order, request.confirmationCode());
        HandoverRecord record =
                handovers.saveAndFlush(
                        new HandoverRecord(
                                id, actual, request.deliveryPlace(), method));
        evidence.attach(id, request.evidenceIds());
        order.invalidateHandoverCode();
        if (order.getReschedule() != null) recordReschedule(order, user, "PROPOSAL_CLOSED", "已登记交付，改期提议结束");
        order.setReschedule(null);
        history.record("HANDOVER", id, null, "RECORDED", user, "卖家登记交付");
        return record;
    }

    @Transactional
    public OrderTicket complete(String user, String id) {
        OrderTicket order = locked(id);
        if (!user.equals(order.getBuyerId())) throw BusinessError.forbidden("只有买家可确认收货");
        if (order.getStatus() == OrderStatus.COMPLETED) return order;
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (order.getTerminationRequester() != null)
            throw BusinessError.conflict("正在协商取消订单，请先撤回或同意终止申请");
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

    private OrderTicket reschedulableOrder(String actor, String id) {
        OrderTicket order = locked(id);
        requireParty(order, actor);
        requireState(order, OrderStatus.PENDING_HANDOVER);
        if (order.getTerminationRequester() != null || handovers.findByOrderId(id).isPresent())
            throw BusinessError.conflict("当前订单无法改期，请查看最新进度");
        return order;
    }

    @Transactional
    public OrderTicket proposeReschedule(String actor, String id, AcceptOrderRequest request) {
        var order = reschedulableOrder(actor, id);
        if (order.getReschedule() != null) throw BusinessError.conflict("已有改期提议等待处理");
        var time = request.agreedDeliveryTime();
        var place = request.agreedDeliveryPlace();
        if (time == null || place == null || place.isBlank()) throw BusinessError.input("请填写交付时间和地点");
        requireFutureMeeting(time);
        if (time.equals(order.getAgreedDeliveryTime()) && place.trim().equals(order.getAgreedDeliveryPlace()))
            throw BusinessError.input("请修改交付时间或地点");
        order.setReschedule(new OrderTicket.Reschedule(UUID.randomUUID().toString(), actor, time, place.trim()));
        recordReschedule(order, actor, "PROPOSAL_SENT", "收到新的改期提议");
        return order;
    }

    private void recordReschedule(OrderTicket order, String actor, String state, String title) {
        var proposal = order.getReschedule();
        String detail = "原约定：" + Objects.toString(order.getAgreedDeliveryTime(), "时间待定").replace('T', ' ') + " · " + Objects.toString(order.getAgreedDeliveryPlace(), "地点待定")
                + "；新提议：" + proposal.getTime().toString().replace('T', ' ') + " · " + proposal.getPlace();
        history.record("RESCHEDULE", order.getId(), null, state, actor, detail);
        String recipient = actor.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
        notices.notifyOnce(state, "ORDER", order.getId(), recipient, proposal.getId(), title, "打开订单可查看时间、地点和处理记录。");
    }

    @Transactional
    public OrderTicket answerReschedule(String actor, String id, String proposalId, boolean accept) {
        var order = reschedulableOrder(actor, id);
        var proposal = order.getReschedule();
        if (proposal == null || !proposal.getId().equals(proposalId)) throw BusinessError.conflict("这份改期提议已失效");
        if (actor.equals(proposal.getRequester())) throw BusinessError.forbidden("请等待交易对方回应");
        recordReschedule(order, actor, accept ? "PROPOSAL_ACCEPTED" : "PROPOSAL_DECLINED",
                accept ? "对方已同意改期" : "对方已拒绝改期，原约定有效");
        if (accept) {
            if (!proposal.getTime().isAfter(LocalDateTime.now())) throw BusinessError.conflict("提议的时间已过，请拒绝后重新约定");
            order.setAgreedDeliveryTime(proposal.getTime());
            order.invalidateHandoverCode();
            order.setDeliveryReminderSent(false);
            order.setAgreedDeliveryPlace(proposal.getPlace());
        }
        order.setReschedule(null);
        return order;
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
            order.invalidateHandoverCode();
            if (order.getReschedule() != null) recordReschedule(order, actor, "PROPOSAL_CLOSED", "订单进入取消协商，改期提议结束");
            order.setReschedule(null);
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
        if (order.getTerminationRequester() != null)
            throw BusinessError.conflict("正在协商取消订单，请先撤回或同意终止申请");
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

    private void requireFutureMeeting(LocalDateTime time) {
        if (!time.isAfter(LocalDateTime.now())) throw BusinessError.input("约定交付时间已过，请选择将来的时间");
    }

    private void requireSeller(String user, OrderTicket order) {
        if (!user.equals(order.getSellerId())) throw BusinessError.forbidden("只有卖家可执行此操作");
    }

    public OrderTicket get(String id) {
        return orders.findById(id).orElseThrow(() -> BusinessError.missing("订单不存在"));
    }
}
