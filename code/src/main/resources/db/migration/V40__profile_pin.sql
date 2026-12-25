-- Explicitly selected public ornament. Private albums never select a badge implicitly.
CREATE TABLE profile_pin (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    stock_id BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
