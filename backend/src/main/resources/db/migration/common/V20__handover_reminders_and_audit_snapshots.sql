ALTER TABLE order_ticket ADD COLUMN delivery_reminder_sent BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX ix_order_delivery_reminder ON order_ticket(status, delivery_reminder_sent, agreed_delivery_time);
ALTER TABLE audit_record ADD COLUMN rejected_snapshot TEXT;
