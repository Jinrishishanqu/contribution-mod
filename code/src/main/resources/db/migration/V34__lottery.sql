-- One pool published by the main node. A draw and its delivery commit together.
CREATE TABLE lottery_settings (
    singleton_id INT NOT NULL PRIMARY KEY,
    pool_json TEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO lottery_settings VALUES (1,'{"price":0,"weights":{}}');

CREATE TABLE lottery_receipt (
    request_id BINARY(16) NOT NULL PRIMARY KEY,
    player_uuid BINARY(16) NOT NULL,
    prize_key VARCHAR(64) NOT NULL,
    prize_name VARCHAR(64) NOT NULL,
    price INT NOT NULL,
    weight INT NOT NULL,
    total_weight INT NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    KEY idx_lottery_history (player_uuid, issued_at),
    CONSTRAINT chk_draw_prize CHECK (price>0 AND weight>0 AND total_weight>=weight)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
