CREATE TABLE player_bookmark (
    player_uuid BINARY(16) NOT NULL,
    kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    saved_at BIGINT NOT NULL,
    PRIMARY KEY (player_uuid,kind,target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE player_decoration (
    player_uuid BINARY(16) NOT NULL,
    slot_name VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    choice_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (player_uuid,slot_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_shop_order_sales ON shop_order(created_at,offer_id);
