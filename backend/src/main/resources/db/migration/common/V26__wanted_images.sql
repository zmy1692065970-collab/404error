CREATE TABLE wanted_image (
    post_id varchar(36) NOT NULL REFERENCES wanted_post(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position BETWEEN 0 AND 2),
    digest varchar(64) NOT NULL,
    PRIMARY KEY (post_id, position)
);
