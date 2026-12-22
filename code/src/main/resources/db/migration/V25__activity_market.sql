-- The personal ledger owns the reward. This column is only its support subtotal.
ALTER TABLE player_activity_credit ADD COLUMN support_units BIGINT NOT NULL DEFAULT 0;

-- Unsettled work only. Keys are merged by the regular statistics journal transaction.
CREATE TABLE stock_work (
    game_day BIGINT NOT NULL,
    industry_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    units BIGINT NOT NULL,
    PRIMARY KEY (game_day, industry_id, player_uuid),
    KEY idx_work_player (player_uuid),
    CONSTRAINT chk_work_units CHECK (units BETWEEN 0 AND 20000)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Exactly nine rows per active accounting day. Empty days never dilute the window.
CREATE TABLE stock_sector_day (
    game_day BIGINT NOT NULL,
    industry_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    units BIGINT NOT NULL,
    builders INT NOT NULL,
    PRIMARY KEY (game_day, industry_id),
    CONSTRAINT chk_sector_units CHECK (units >= 0 AND builders >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE INDEX idx_stock_swan_news ON stock_swan_candidate (news_until_clock);
CREATE INDEX idx_stock_position_listing ON stock_position (stock_id, quantity);
