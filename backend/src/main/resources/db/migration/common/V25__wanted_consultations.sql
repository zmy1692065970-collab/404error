ALTER TABLE consultation ALTER COLUMN item_id DROP NOT NULL;
ALTER TABLE consultation ALTER COLUMN item_title TYPE varchar(60);
ALTER TABLE consultation ADD COLUMN wanted_id varchar(36) REFERENCES wanted_post(id);
ALTER TABLE consultation ADD CONSTRAINT ck_consultation_subject CHECK (
    (item_id IS NULL AND wanted_id IS NOT NULL) OR (item_id IS NOT NULL AND wanted_id IS NULL)
);
ALTER TABLE consultation ADD CONSTRAINT uk_wanted_consultation UNIQUE (wanted_id, seller_id);
ALTER TABLE consultation_message ADD COLUMN shared_item_id varchar(255) REFERENCES item(id);
ALTER TABLE consultation_message ADD CONSTRAINT uk_shared_consultation_item UNIQUE (consultation_id, shared_item_id);
