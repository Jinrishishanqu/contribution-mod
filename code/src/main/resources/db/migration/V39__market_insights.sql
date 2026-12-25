CREATE TABLE market_watch (
    player_uuid BINARY(16) NOT NULL,
    stock_id BIGINT NOT NULL,
    target_price INT NOT NULL DEFAULT 0,
    direction INT NOT NULL DEFAULT 0,
    triggered_at BIGINT NULL,
    PRIMARY KEY (player_uuid, stock_id),
    KEY idx_watch_enabled (direction,stock_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_work_day (
    company_key VARCHAR(16) NOT NULL,
    quote_day BIGINT NOT NULL,
    units BIGINT NOT NULL,
    PRIMARY KEY(company_key,quote_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_payout (
    stock_id BIGINT NOT NULL,
    week_end BIGINT NOT NULL,
    budget INT NOT NULL,
    distributed INT NOT NULL,
    PRIMARY KEY(stock_id,week_end)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_badge (
    player_uuid BINARY(16) NOT NULL,
    stock_id BIGINT NOT NULL,
    granted_hour BIGINT NOT NULL,
    PRIMARY KEY (player_uuid,stock_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_contest (
    player_uuid BINARY(16) NOT NULL,
    week_start BIGINT NOT NULL,
    stock_id BIGINT NOT NULL,
    entry_price INT NOT NULL,
    close_price INT NULL,
    PRIMARY KEY (player_uuid,week_start),
    KEY idx_contest_week (week_start,stock_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_report_clock (
    singleton_id INT NOT NULL PRIMARY KEY,
    since_hour BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
