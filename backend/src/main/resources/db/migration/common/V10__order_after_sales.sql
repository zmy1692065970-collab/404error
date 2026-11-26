ALTER TABLE order_ticket ADD COLUMN manual_review boolean NOT NULL DEFAULT false;
UPDATE order_ticket SET manual_review=true WHERE status IN ('PENDING_SELLER_CONFIRM','PENDING_HANDOVER','RETURNING','DISPUTED')
AND seller_id IN (SELECT id FROM user_account WHERE account_status='BANNED');
ALTER TABLE order_ticket ADD COLUMN termination_requester varchar(255) REFERENCES user_account(id);
ALTER TABLE order_ticket ADD COLUMN termination_reason varchar(255);
ALTER TABLE item ADD COLUMN return_hold_order_id varchar(255) REFERENCES order_ticket(id);
CREATE TABLE return_request (
    order_id varchar(255) PRIMARY KEY REFERENCES order_ticket(id),
    reason varchar(255) NOT NULL,
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    seller_response varchar(255), responded_at timestamp
);
CREATE TABLE dispute_ticket (
    order_id varchar(255) PRIMARY KEY REFERENCES return_request(order_id),
    opened_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decision varchar(32), reason varchar(255),
    decided_by varchar(255) REFERENCES user_account(id), decided_at timestamp
);
