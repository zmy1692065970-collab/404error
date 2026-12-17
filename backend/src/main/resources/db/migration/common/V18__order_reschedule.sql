ALTER TABLE order_ticket ADD COLUMN proposal_id VARCHAR(36);
ALTER TABLE order_ticket ADD COLUMN proposal_requester VARCHAR(64);
ALTER TABLE order_ticket ADD COLUMN proposed_time TIMESTAMP;
ALTER TABLE order_ticket ADD COLUMN proposed_place VARCHAR(255);
