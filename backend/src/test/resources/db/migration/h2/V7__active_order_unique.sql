-- H2 通过可空生成列实现与 PostgreSQL 部分唯一索引一致的占用约束。
ALTER TABLE order_ticket ADD COLUMN active_item_id varchar(255)
    GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING_SELLER_CONFIRM', 'PENDING_HANDOVER', 'RETURNING', 'DISPUTED') THEN item_id ELSE NULL END);
CREATE UNIQUE INDEX uk_order_active_item ON order_ticket(active_item_id);
