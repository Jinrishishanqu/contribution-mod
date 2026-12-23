-- Only shares continuously held since the previous Monday can earn a dividend.
ALTER TABLE stock_position ADD COLUMN eligible INT NOT NULL DEFAULT 0;

-- Capped, anonymous hourly totals. Retain only the rolling seven days.
CREATE TABLE stock_company_hour (
    epoch_hour BIGINT NOT NULL,
    company_key VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    units INT NOT NULL,
    PRIMARY KEY (epoch_hour, company_key),
    CONSTRAINT chk_company_hour_units CHECK (units BETWEEN 0 AND 40000)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE stock_company (
    stock_id BIGINT NOT NULL PRIMARY KEY,
    company_key VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fair INT NOT NULL,
    supply INT NOT NULL DEFAULT 0,
    points24 INT NOT NULL DEFAULT 0,
    points168 INT NOT NULL DEFAULT 0,
    budget INT NOT NULL DEFAULT 0,
    business VARCHAR(128) NOT NULL,
    last_dividend INT NOT NULL DEFAULT 0,
    last_budget INT NOT NULL DEFAULT 0,
    UNIQUE KEY uq_stock_company_key (company_key),
    CONSTRAINT chk_company_supply CHECK (fair > 0 AND supply >= 0),
    CONSTRAINT chk_company_points CHECK (points24 BETWEEN 0 AND 48000
        AND points168 BETWEEN points24 AND 336000),
    CONSTRAINT chk_company_budget CHECK (budget BETWEEN 0 AND 12
        AND last_budget BETWEEN 0 AND 12 AND last_dividend BETWEEN 0 AND last_budget)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
