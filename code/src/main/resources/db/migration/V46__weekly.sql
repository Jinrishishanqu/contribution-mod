-- Week starts are UTC Monday epoch seconds. The clock row serializes publication across restarts.
CREATE TABLE weekly_clock (
    singleton_id INT NOT NULL PRIMARY KEY,
    next_week BIGINT NOT NULL,
    CONSTRAINT chk_weekly_clock CHECK (singleton_id=1 AND next_week>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO weekly_clock(singleton_id,next_week) VALUES(1,0);

-- Only aggregate business facts are frozen. Player-written material is resolved again on every read.
CREATE TABLE weekly_issue (
    week_start BIGINT NOT NULL PRIMARY KEY,
    published_at BIGINT NOT NULL,
    commissions BIGINT NOT NULL,
    paid_jobs BIGINT NOT NULL,
    paid_points BIGINT NOT NULL,
    challenge_title VARCHAR(32) NOT NULL,
    challenge_phase VARCHAR(8) NOT NULL,
    participants INT NOT NULL,
    medals INT NOT NULL,
    first_hour BIGINT NOT NULL,
    last_hour BIGINT NOT NULL,
    lead_id BIGINT NOT NULL,
    lead_name VARCHAR(100) NOT NULL,
    lead_points BIGINT NOT NULL,
    dividends BIGINT NOT NULL,
    CONSTRAINT chk_weekly_time CHECK (week_start>0 AND published_at>=week_start+604800)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX ix_landmark_public_registration ON landmark(archived,created_at,landmark_id);
CREATE INDEX ix_facility_weekly_repair ON facility_repair(closed_at,landmark_id);
CREATE INDEX ix_market_weekly_work ON market_work_day(quote_day,company_key);
CREATE INDEX ix_market_weekly_payout ON market_payout(week_end);
