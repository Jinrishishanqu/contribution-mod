-- One order identity for a review, regardless of which backend confirms it.
CREATE TABLE shop_review (
    order_id BINARY(16) NOT NULL PRIMARY KEY,
    player_uuid BINARY(16) NOT NULL,
    offer_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    unit_price INT NOT NULL,
    revision BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    CONSTRAINT chk_review_qty CHECK (quantity BETWEEN 1 AND 64),
    CONSTRAINT chk_review_price CHECK (unit_price > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_shop_review_expiry ON shop_review(expires_at);

-- Keep the original immutable item_count for receipts. An in-flight inventory mutation
-- cannot be replayed safely just because the server's lease has expired.
ALTER TABLE reward_delivery ADD COLUMN delivered_count INT NOT NULL DEFAULT 0;
ALTER TABLE reward_delivery ADD COLUMN handoff_token BINARY(16) NULL;
UPDATE reward_delivery SET delivered_count=item_count WHERE status='DELIVERED';
ALTER TABLE reward_delivery ADD CONSTRAINT chk_delivered_count CHECK (delivered_count BETWEEN 0 AND item_count);
CREATE UNIQUE INDEX uq_reward_handoff ON reward_delivery(handoff_token);
