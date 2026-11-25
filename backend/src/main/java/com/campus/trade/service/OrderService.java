package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class OrderService
{
    private final ItemRepository items;
    private final OrderRepository orders;
    private final HandoverRepository handovers;
    private final ReviewRepository reviews;
    public OrderService(ItemRepository i, OrderRepository o, HandoverRepository h, ReviewRepository r)
    {
        items = i;
        orders = o;
        handovers = h;
        reviews = r;
    }

    @Transactional
    public OrderTicket create(String buyer, OrderRequest r)
    {
        Item i = items.findByIdForUpdate(r.itemId()).orElseThrow();
        if (!i.getStatus().equals(ItemStatus.LISTED))
            throw new IllegalArgumentException("item is not listed");
        if (i.getSellerId().equals(buyer))
            throw new SecurityException("seller cannot buy own item");
        i.setStatus(ItemStatus.RESERVED);
        items.save(i);
        OrderTicket o = new OrderTicket();
        o.setItemId(i.getId());
        o.setBuyerId(buyer);
        o.setSellerId(i.getSellerId());
        o.setPrice(i.getPrice());
        o.setDeliveryMethod(i.getDeliveryMethod());
        o.setAgreedDeliveryTime(r.agreedDeliveryTime());
        o.setAgreedDeliveryPlace(r.agreedDeliveryPlace());
        return orders.save(o);
    }

    public List<OrderTicket> list(String user)
    {
        return orders.findByBuyerIdOrSellerIdOrderByCreatedAtDesc(user, user);
    }

    @Transactional
    public OrderTicket sellerConfirm(String user, String id)
    {
        OrderTicket o = get(id);
        if (!o.getSellerId().equals(user))
            throw new SecurityException("only seller");
        if (o.getStatus() != OrderStatus.PENDING_SELLER_CONFIRM)
            throw new IllegalArgumentException("invalid order state");
        o.setStatus(OrderStatus.PENDING_HANDOVER);
        return orders.save(o);
    }

    /**
     * 卖家拒绝订单：仅限待确认状态，必须填写原因；订单取消并释放商品（FR-06-06）。
     */
    @Transactional
    public OrderTicket reject(String user, String id, String reason)
    {
        OrderTicket o = get(id);
        if (!o.getSellerId().equals(user))
            throw new SecurityException("only seller");
        if (o.getStatus() != OrderStatus.PENDING_SELLER_CONFIRM)
            throw new IllegalArgumentException("order is not awaiting seller confirmation");
        if (reason == null || reason.isBlank())
            throw new IllegalArgumentException("reject reason is required");
        o.setStatus(OrderStatus.CANCELLED);
        o.setCancelReason(reason.trim());
        releaseItem(o.getItemId());
        return orders.save(o);
    }

    @Transactional
    public HandoverRecord handover(String user, String id, HandoverRequest r)
    {
        OrderTicket o = get(id);
        if (!o.getSellerId().equals(user))
            throw new SecurityException("only seller");
        if (o.getStatus() != OrderStatus.PENDING_HANDOVER)
            throw new IllegalArgumentException("seller must confirm first");
        return handovers.save(new HandoverRecord(id, r.actualDeliveryTime(), r.deliveryPlace(), o.getDeliveryMethod()));
    }

    /**
     * 卖家登记线下已收款：只勾选事实，不接在线支付（FR-06-09）。
     */
    @Transactional
    public OrderTicket markPaid(String user, String id)
    {
        OrderTicket o = get(id);
        if (!o.getSellerId().equals(user))
            throw new SecurityException("only seller");
        if (o.getStatus() == OrderStatus.CANCELLED)
            throw new IllegalArgumentException("cancelled order cannot be marked as paid");
        o.setPaidOffline(true);
        return orders.save(o);
    }

    @Transactional
    public OrderTicket complete(String user, String id)
    {
        OrderTicket o = get(id);
        if (!o.getBuyerId().equals(user))
            throw new SecurityException("only buyer");
        HandoverRecord h = handovers.findByOrderId(id).orElseThrow(() -> new IllegalArgumentException("handover not recorded"));
        h.setBuyerConfirmed(true);
        handovers.save(h);
        o.setStatus(OrderStatus.COMPLETED);
        Item i = items.findByIdForUpdate(o.getItemId()).orElseThrow();
        i.setStatus(ItemStatus.SOLD);
        items.save(i);
        return orders.save(o);
    }

    /**
     * 取消订单：只允许卖家确认前取消，避免已进入交付环节的订单被单方面取消（FR-06-04）。
     */
    @Transactional
    public OrderTicket cancel(String user, String id)
    {
        OrderTicket o = get(id);
        if (!o.getBuyerId().equals(user) && !o.getSellerId().equals(user))
            throw new SecurityException("not an order participant");
        if (o.getStatus() != OrderStatus.PENDING_SELLER_CONFIRM)
            throw new IllegalArgumentException("order can only be cancelled before seller confirmation");
        o.setStatus(OrderStatus.CANCELLED);
        o.setCancelReason(o.getBuyerId().equals(user) ? "cancelled by buyer" : "cancelled by seller");
        releaseItem(o.getItemId());
        return orders.save(o);
    }

    /**
     * 定时任务入口：待卖家确认超过 24 小时的订单自动取消并释放商品（FR-06-07）。
     *
     * @return 本次处理的订单数
     */
    @Transactional
    public int cancelExpired()
    {
        LocalDateTime deadline = LocalDateTime.now().minusHours(24);
        List<OrderTicket> expired = orders.findByStatusAndCreatedAtBefore(OrderStatus.PENDING_SELLER_CONFIRM, deadline);
        for (OrderTicket o : expired)
        {
            o.setStatus(OrderStatus.CANCELLED);
            o.setCancelReason("seller confirmation timeout (24h)");
            releaseItem(o.getItemId());
            orders.save(o);
        }
        return expired.size();
    }

    public OrderTicket get(String id)
    {
        return orders.findById(id).orElseThrow();
    }

    public Review review(String user, String id, ReviewRequest r)
    {
        OrderTicket o = get(id);
        if (o.getStatus() != OrderStatus.COMPLETED)
            throw new IllegalArgumentException("order not completed");
        if (!o.getBuyerId().equals(user) && !o.getSellerId().equals(user))
            throw new SecurityException("not an order participant");
        if (reviews.existsByOrderIdAndReviewerId(id, user))
            throw new IllegalArgumentException("review already submitted");
        String expected = o.getBuyerId().equals(user) ? o.getSellerId() : o.getBuyerId();
        if (!expected.equals(r.revieweeId()))
            throw new SecurityException("invalid reviewee");
        Review x = new Review();
        x.setOrderId(id);
        x.setReviewerId(user);
        x.setRevieweeId(expected);
        x.setRating(r.rating());
        x.setContent(r.content());
        x.setAnonymous(r.anonymous());
        return reviews.save(x);
    }

    private void releaseItem(String itemId)
    {
        Item i = items.findByIdForUpdate(itemId).orElseThrow();
        if (i.getStatus() == ItemStatus.RESERVED)
            i.setStatus(ItemStatus.LISTED);
        items.save(i);
    }
}