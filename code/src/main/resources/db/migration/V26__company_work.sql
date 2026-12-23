-- UTC capture hours are independent of the overworld day and of player support.
-- The market cutover installs the singleton atomically with the first company quotes.
CREATE TABLE company_clock (
    singleton_id INT NOT NULL PRIMARY KEY,
    epoch_hour BIGINT NOT NULL,
    CONSTRAINT chk_company_clock CHECK (singleton_id = 1 AND epoch_hour >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE company_work (
    epoch_hour BIGINT NOT NULL,
    company_key VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    units BIGINT NOT NULL,
    PRIMARY KEY (epoch_hour, company_key, player_uuid),
    KEY idx_company_work_player (player_uuid),
    CONSTRAINT chk_company_work_hour CHECK (epoch_hour >= 0),
    CONSTRAINT chk_company_work_units CHECK (units BETWEEN 0 AND 20000)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
