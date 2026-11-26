package com.campus.trade.api;

import com.campus.trade.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 订单接口：从下单到完成的全部动作。所有接口都从 Authentication 取当前用户，
 * 具体的“谁能做什么”由 OrderService 校验（买卖双方身份、状态机）。
 */
@RestController
@RequestMapping("/api")
public class OrderController
{
    private final OrderService s;
    public OrderController(OrderService s)
    {
        this.s = s;
    }

    /** 买家下单：商品被锁定为 RESERVED，生成待卖家确认的订单 */
    @PostMapping("/orders")
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody OrderRequest r)
    {
        return ApiResponse.ok(s.create(a.getName(), r));
    }

    /** 我参与的订单（买或卖），按时间倒序 */
    @GetMapping("/orders")
    public ApiResponse<?> list(Authentication a)
    {
        return ApiResponse.ok(s.list(a.getName()));
    }

    /** 卖家确认接单，进入待交付 */
    @PostMapping("/orders/{id}/seller-confirm")
    public ApiResponse<?> confirm(Authentication a, @PathVariable String id)
    {
        return ApiResponse.ok(s.sellerConfirm(a.getName(), id));
    }

    /** 卖家拒绝订单：必须给出理由，订单取消并释放商品 */
    @PostMapping("/orders/{id}/reject")
    public ApiResponse<?> reject(Authentication a, @PathVariable String id, @Valid @RequestBody RejectRequest r)
    {
        return ApiResponse.ok(s.reject(a.getName(), id, r.reason()));
    }

    /** 卖家登记“线下已收款”（仅记录事实，不接在线支付） */
    @PostMapping("/orders/{id}/paid")
    public ApiResponse<?> paid(Authentication a, @PathVariable String id)
    {
        return ApiResponse.ok(s.markPaid(a.getName(), id));
    }

    /** 卖家登记实际交付时间与地点，生成交付凭证 */
    @PostMapping("/orders/{id}/handover")
    public ApiResponse<?> handover(Authentication a, @PathVariable String id, @Valid @RequestBody HandoverRequest r)
    {
        return ApiResponse.ok(s.handover(a.getName(), id, r));
    }

    /** 买家确认收货：订单完成，商品置为已售出 */
    @PostMapping("/orders/{id}/complete")
    public ApiResponse<?> complete(Authentication a, @PathVariable String id)
    {
        return ApiResponse.ok(s.complete(a.getName(), id));
    }

    /** 取消订单：仅卖家确认前允许，取消后商品回到在售状态 */
    @PostMapping("/orders/{id}/cancel")
    public ApiResponse<?> cancel(Authentication a, @PathVariable String id)
    {
        return ApiResponse.ok(s.cancel(a.getName(), id));
    }

    /** 订单完成后互评：被评价人必须是交易对手方，且同一订单每人只能评一次 */
    @PostMapping("/orders/{id}/reviews")
    public ApiResponse<?> review(Authentication a, @PathVariable String id, @Valid @RequestBody ReviewRequest r)
    {
        return ApiResponse.ok(s.review(a.getName(), id, r));
    }
}