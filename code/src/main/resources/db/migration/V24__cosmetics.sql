ALTER TABLE shop_offer ADD COLUMN cosmetic_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL;
CREATE UNIQUE INDEX uq_shop_cosmetic_key ON shop_offer (cosmetic_key);

CREATE TABLE player_cosmetic (
    player_uuid BINARY(16) NOT NULL,
    cosmetic_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_id BINARY(16) NOT NULL,
    unlocked_at DATETIME(6) NOT NULL,
    equipped BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (player_uuid, cosmetic_key),
    UNIQUE KEY uq_cosmetic_receipt (receipt_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
