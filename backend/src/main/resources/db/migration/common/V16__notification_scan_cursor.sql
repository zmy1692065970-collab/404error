CREATE TABLE notification_scan_cursor (
    scan_key varchar(100) PRIMARY KEY,
    last_id varchar(255) NOT NULL
);
CREATE INDEX ix_item_status_id ON item(status, id);
CREATE INDEX ix_order_status_id ON order_ticket(status, id);
CREATE INDEX ix_report_status_id ON report_ticket(status, id);
