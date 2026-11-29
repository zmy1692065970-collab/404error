-- 取消或结束的历史订单可以保留，当前占用同一商品的订单只能有一条。
CREATE UNIQUE INDEX uk_order_active_item ON order_ticket(item_id)
WHERE status IN ('PENDING_SELLER_CONFIRM', 'PENDING_HANDOVER', 'RETURNING', 'DISPUTED');
