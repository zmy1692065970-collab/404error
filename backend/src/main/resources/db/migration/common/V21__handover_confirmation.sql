ALTER TABLE order_ticket ADD COLUMN handover_code_hash varchar(100);
ALTER TABLE order_ticket ADD COLUMN handover_code_expiry timestamp;
ALTER TABLE order_ticket ADD COLUMN handover_code_attempts integer NOT NULL DEFAULT 0;

UPDATE order_ticket o SET delivery_method = COALESCE(
    (SELECT i.delivery_method FROM item i WHERE i.id = o.item_id), 'IN_PERSON'
) WHERE o.delivery_method IS NULL AND o.status IN ('PENDING_SELLER_CONFIRM', 'PENDING_HANDOVER');
