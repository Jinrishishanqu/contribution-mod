-- One transaction lock for the six lots, shop ownership and account migrations.
CREATE TABLE auction_state (
    singleton_id INT NOT NULL PRIMARY KEY,
    period_no BIGINT NOT NULL,
    CONSTRAINT chk_auction_singleton CHECK (singleton_id = 1)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
INSERT INTO auction_state (singleton_id, period_no) VALUES (1, -1);

CREATE TABLE auction_lot (
    lot_id BIGINT NOT NULL PRIMARY KEY,
    period_no BIGINT NOT NULL,
    cosmetic_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    item_name VARCHAR(64) NOT NULL,
    start_price INT NOT NULL,
    price INT NOT NULL DEFAULT 0,
    leader_uuid BINARY(16) NULL,
    leader_name VARCHAR(16) NULL,
    leader_request BINARY(16) NULL,
    phase VARCHAR(12) NOT NULL DEFAULT 'OPEN',
    UNIQUE KEY uq_auction_lot (period_no, cosmetic_key),
    KEY idx_auction_leader (leader_uuid, phase, cosmetic_key),
    CONSTRAINT chk_auction_phase CHECK (phase IN ('OPEN', 'UNSOLD', 'WON', 'REFUNDED')),
    CONSTRAINT chk_auction_price CHECK (start_price > 0 AND
        ((price = 0 AND leader_uuid IS NULL AND leader_name IS NULL AND leader_request IS NULL AND phase IN ('OPEN','UNSOLD'))
        OR (price >= start_price AND leader_uuid IS NOT NULL AND leader_name IS NOT NULL AND leader_request IS NOT NULL AND phase <> 'UNSOLD')))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- The most recent successful bid carries the full escrow, including earlier self-raises.
CREATE TABLE auction_bid (
    bid_no BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BINARY(16) NOT NULL,
    lot_id BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    amount INT NOT NULL,
    debited INT NOT NULL,
    bid_at BIGINT NOT NULL,
    refund_due INT NOT NULL DEFAULT 0,
    UNIQUE KEY uq_auction_request (request_id),
    KEY idx_auction_history (player_uuid, bid_no),
    KEY idx_auction_refund (player_uuid, refund_due),
    CONSTRAINT chk_auction_amount CHECK (debited BETWEEN 1 AND amount AND refund_due BETWEEN 0 AND amount)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
