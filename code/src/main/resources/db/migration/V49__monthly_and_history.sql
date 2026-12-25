-- Batch-idempotent player counters. Month keys use YYYYMM in the check-in timezone.
CREATE TABLE monthly_build (
    player_uuid BINARY(16) NOT NULL,
    month_key INT NOT NULL,
    industry_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    placed DECIMAL(32,0) NOT NULL,
    mined DECIMAL(32,0) NOT NULL,
    points DECIMAL(32,0) NOT NULL,
    PRIMARY KEY (player_uuid, month_key, industry_id),
    KEY ix_monthly_industry (month_key,industry_id,player_uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE monthly_preference (
    player_uuid BINARY(16) NOT NULL,
    month_key INT NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    cover VARCHAR(16) NOT NULL DEFAULT 'book',
    PRIMARY KEY (player_uuid,month_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- NULL distinguishes old completions without a trustworthy acceptance time.
ALTER TABLE verified_task ADD COLUMN completed_at DATETIME(6) NULL;
CREATE INDEX ix_task_completion ON verified_task(worker_uuid,completed_at);
CREATE INDEX ix_timeline_facility ON landmark(completed_at,landmark_id);

CREATE TABLE monthly_clock (
    singleton_id INT NOT NULL PRIMARY KEY,
    coverage_start DATETIME(6) NOT NULL,
    next_year INT NOT NULL DEFAULT 0,
    last_income BIGINT NOT NULL DEFAULT 0,
    last_event BIGINT NOT NULL DEFAULT 0,
    visitors INT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO monthly_clock(singleton_id,coverage_start) VALUES(1,CURRENT_TIMESTAMP(6));

CREATE TABLE monthly_income (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    running_income BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- The evidence is frozen, but visibility still depends on the original event/facility.
CREATE TABLE monthly_honor (
    honor_key VARCHAR(140) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    achieved_at BIGINT NOT NULL,
    headline VARCHAR(120) NOT NULL,
    evidence VARCHAR(512) NOT NULL,
    event_id BIGINT NULL,
    landmark_id BIGINT NULL,
    KEY ix_honor_time (achieved_at,honor_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
