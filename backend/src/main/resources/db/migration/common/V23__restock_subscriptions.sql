CREATE TABLE restock_subscription (
    id varchar(36) PRIMARY KEY,
    user_id varchar(255) NOT NULL REFERENCES user_account(id),
    category_id varchar(255) NOT NULL REFERENCES category(id),
    title varchar(40) NOT NULL,
    title_key varchar(120) NOT NULL,
    max_price numeric(10,2) CHECK (max_price >= 0),
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (category_id, title_key, user_id)
);
