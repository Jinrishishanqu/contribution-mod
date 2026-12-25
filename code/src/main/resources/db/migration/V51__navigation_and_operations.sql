ALTER TABLE facility_manual ADD COLUMN stored_goods VARCHAR(88) NOT NULL DEFAULT '';
ALTER TABLE facility_manual ADD COLUMN product_aliases VARCHAR(62) NOT NULL DEFAULT '';
ALTER TABLE facility_manual ADD COLUMN checked_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE facility_repair ADD COLUMN reporter_closed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE reward_delivery ADD COLUMN handoff_node VARCHAR(64) NOT NULL DEFAULT '';
CREATE INDEX idx_reward_review ON reward_delivery(status,lease_until);
CREATE TABLE delivery_review (
    handoff_token BINARY(16) NOT NULL PRIMARY KEY,
    delivery_id BINARY(16) NOT NULL,
    origin_node VARCHAR(64) NOT NULL,
    review_node VARCHAR(64) NOT NULL,
    operator_id VARCHAR(64) NOT NULL,
    previous_count INT NOT NULL,
    inserted_count INT NOT NULL,
    remaining_count INT NOT NULL,
    reviewed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    KEY idx_delivery_review (delivery_id,reviewed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE contribution_node_build (
    node_id VARCHAR(64) NOT NULL PRIMARY KEY,
    build_id VARCHAR(32) NOT NULL,
    schema_level INT NOT NULL,
    main_node BOOLEAN NOT NULL,
    registered_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
