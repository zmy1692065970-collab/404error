CREATE TABLE item_price_offer (
    id varchar(36) PRIMARY KEY,
    item_id varchar(255) NOT NULL REFERENCES item(id),
    buyer_id varchar(255) NOT NULL REFERENCES user_account(id),
    listing_revision bigint NOT NULL,
    amount numeric(10,2) NOT NULL CHECK (amount > 0),
    status varchar(12) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ix_offer_listing ON item_price_offer(item_id, listing_revision, buyer_id, status);
