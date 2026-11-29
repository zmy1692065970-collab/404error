-- 交易主表的外键和唯一约束由数据库保证，各模块在后续版本增量迁移。
CREATE TABLE user_account (
    id varchar(255) PRIMARY KEY,
    student_id varchar(12) NOT NULL,
    nickname varchar(16) NOT NULL,
    real_name varchar(255) NOT NULL,
    college varchar(255) NOT NULL,
    phone varchar(255), email varchar(255), password_hash varchar(255),
    account_status varchar(255), role varchar(255), created_at timestamp,
    CONSTRAINT uk_student_id UNIQUE (student_id)
);
CREATE TABLE category (
    id varchar(255) PRIMARY KEY, name varchar(255) NOT NULL,
    sort_order integer NOT NULL, active boolean NOT NULL,
    CONSTRAINT uk_category_name UNIQUE (name)
);
CREATE TABLE item (
    id varchar(255) PRIMARY KEY,
    seller_id varchar(255) NOT NULL REFERENCES user_account(id),
    category_id varchar(255) NOT NULL REFERENCES category(id),
    title varchar(40) NOT NULL, description varchar(1000) NOT NULL,
    price numeric(10,2) NOT NULL, item_condition varchar(255),
    delivery_method varchar(255), status varchar(255), reject_reason varchar(255),
    view_count integer NOT NULL, published_at timestamp, listed_at timestamp,
    created_at timestamp, version bigint NOT NULL
);
CREATE INDEX ix_item_status_created ON item(status, created_at);
CREATE TABLE order_ticket (
    id varchar(255) PRIMARY KEY, item_id varchar(255) REFERENCES item(id),
    buyer_id varchar(255) REFERENCES user_account(id), seller_id varchar(255) REFERENCES user_account(id),
    price numeric(38,2), delivery_method varchar(255), agreed_delivery_time timestamp,
    agreed_delivery_place varchar(255), status varchar(255), paid_offline boolean NOT NULL,
    cancel_reason varchar(255), created_at timestamp
);
CREATE TABLE handover_record (
    id varchar(255) PRIMARY KEY, order_id varchar(255) REFERENCES order_ticket(id),
    actual_delivery_time timestamp, delivery_place varchar(255), delivery_method varchar(255),
    seller_recorded boolean NOT NULL, buyer_confirmed boolean NOT NULL,
    CONSTRAINT uk_handover_order UNIQUE(order_id)
);
CREATE TABLE favorite (
    id varchar(255) PRIMARY KEY, user_id varchar(255) NOT NULL REFERENCES user_account(id),
    item_id varchar(255) NOT NULL REFERENCES item(id), created_at timestamp,
    CONSTRAINT uk_user_item UNIQUE(user_id,item_id)
);
CREATE TABLE review (
    id varchar(255) PRIMARY KEY, order_id varchar(255) REFERENCES order_ticket(id),
    reviewer_id varchar(255) REFERENCES user_account(id), reviewee_id varchar(255) REFERENCES user_account(id),
    rating integer NOT NULL, content varchar(500), anonymous boolean NOT NULL, created_at timestamp,
    CONSTRAINT uk_review_order_reviewer UNIQUE(order_id,reviewer_id)
);
CREATE TABLE audit_record (
    id varchar(255) PRIMARY KEY, item_id varchar(255) REFERENCES item(id),
    auditor_id varchar(255) REFERENCES user_account(id), approved boolean NOT NULL,
    reject_reason varchar(255), created_at timestamp
);
CREATE TABLE report_ticket (
    id varchar(255) PRIMARY KEY, reporter_id varchar(255) REFERENCES user_account(id),
    reported_user_id varchar(255) REFERENCES user_account(id), reported_item_id varchar(255) REFERENCES item(id),
    report_type varchar(255), description text NOT NULL, status varchar(255),
    reviewer_id varchar(255) REFERENCES user_account(id), reviewed_at timestamp, created_at timestamp
);

-- 分类属于正式基础数据，由 Flyway 在每个环境初始化一次。
INSERT INTO category(id, name, sort_order, active) VALUES
    ('cat-textbook', '教材', 1, true), ('cat-electronics', '电子产品', 2, true),
    ('cat-sports', '运动器材', 3, true), ('cat-daily', '生活用品', 4, true),
    ('cat-ticket', '票券', 5, true), ('cat-other', '其他', 6, true);
