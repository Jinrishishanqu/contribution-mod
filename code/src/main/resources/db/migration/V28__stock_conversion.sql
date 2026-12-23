-- Keep the original lots for auditing the one-time redemption, including locked shares.
CREATE TABLE stock_conversion (
    stock_id BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    quantity INT NOT NULL,
    bought_day BIGINT NOT NULL,
    bought_quantity INT NOT NULL,
    price INT NOT NULL,
    game_day BIGINT NOT NULL,
    converted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (stock_id, player_uuid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
