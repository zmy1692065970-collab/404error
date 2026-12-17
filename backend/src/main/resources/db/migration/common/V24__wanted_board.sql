CREATE TABLE wanted_post (
    id varchar(36) PRIMARY KEY,
    owner_id varchar(255) NOT NULL REFERENCES user_account(id),
    title varchar(60) NOT NULL,
    description varchar(500) NOT NULL,
    budget numeric(10,2) NOT NULL CHECK (budget > 0),
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    closed boolean NOT NULL DEFAULT false
);
CREATE INDEX ix_wanted_open ON wanted_post(closed, created_at);
CREATE INDEX ix_wanted_owner ON wanted_post(owner_id, created_at);
CREATE TABLE wanted_reply (
    post_id varchar(36) NOT NULL REFERENCES wanted_post(id),
    item_id varchar(255) NOT NULL REFERENCES item(id),
    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(post_id, item_id)
);
