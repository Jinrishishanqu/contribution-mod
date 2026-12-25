-- No inferred opens or ranges from pre-migration closing prices.
-- Sparse observations only. Stock trade volume is derived from the indexed immutable fills.
CREATE TABLE stock_candle (
    stock_id BIGINT NOT NULL,
    quote_day BIGINT NOT NULL,
    open_price INT NOT NULL,
    high_price INT NOT NULL,
    low_price INT NOT NULL,
    close_price INT NOT NULL,
    fair_close INT NOT NULL,
    complete_open BOOLEAN NOT NULL,
    PRIMARY KEY(stock_id,quote_day),
    CONSTRAINT chk_candle_range CHECK (
        low_price>0 AND fair_close>0 AND low_price<=high_price
        AND open_price BETWEEN low_price AND high_price
        AND close_price BETWEEN low_price AND high_price)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_analysis_facility_date ON landmark(archived,completed_at,landmark_id);
CREATE INDEX ix_analysis_challenge_date ON verified_challenge_week(succeeded,closed_at,week_start);
CREATE INDEX ix_analysis_featured_facility ON community_event(landmark_id,category,hidden);
CREATE INDEX ix_analysis_records ON market_work_day(company_key,units,quote_day);
