ALTER TABLE item ALTER COLUMN category_id DROP NOT NULL;
ALTER TABLE item ALTER COLUMN title DROP NOT NULL;
ALTER TABLE item ALTER COLUMN description DROP NOT NULL;
ALTER TABLE item ALTER COLUMN price DROP NOT NULL;
ALTER TABLE item ADD COLUMN claimed_by VARCHAR(255);
ALTER TABLE item ADD COLUMN rejected_digest VARCHAR(64);
CREATE TABLE item_image (
    id VARCHAR(255) PRIMARY KEY,
    item_id VARCHAR(255) NOT NULL REFERENCES item(id),
    digest VARCHAR(64) NOT NULL,
    content_type VARCHAR(32) NOT NULL,
    position INTEGER NOT NULL,
    UNIQUE (item_id, digest),
    UNIQUE (item_id, position)
);
CREATE INDEX idx_item_seller_status ON item(seller_id, status);
