package com.campus.trade.domain;

/**
 * 商品状态机：
 * DRAFT 草稿 -> PENDING_REVIEW 待审核 -> LISTED 在售；审核不通过为 REJECTED（可改后重新提交）。
 * 下单瞬间由 LISTED 变 RESERVED（锁定，防止一物多卖），成交后 SOLD。
 * DELISTED=卖家主动下架；FROZEN=举报成立后被冻结。
 */
public enum ItemStatus
{
    DRAFT, PENDING_REVIEW, REJECTED, LISTED, RESERVED, SOLD, DELISTED, FROZEN
}