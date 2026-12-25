-- One frozen target scale per Monday, independent counters per contributor.
CREATE TABLE verified_challenge_week (
    week_start BIGINT NOT NULL PRIMARY KEY,
    theme_key VARCHAR(24) NOT NULL,
    scale_factor INT NOT NULL,
    closed_at BIGINT NULL,
    succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    participants INT NOT NULL DEFAULT 0,
    medal_count INT NOT NULL DEFAULT 0,
    KEY idx_ch_week_open (closed_at,week_start),
    CONSTRAINT chk_ch_scale CHECK (scale_factor BETWEEN 1 AND 6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE verified_challenge_score (
    week_start BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    goal_a BIGINT NOT NULL,
    goal_b BIGINT NOT NULL,
    goal_c BIGINT NOT NULL,
    PRIMARY KEY (week_start,player_uuid),
    KEY idx_ch_score_owner (player_uuid),
    CONSTRAINT chk_ch_score CHECK (goal_a>=0 AND goal_b>=0 AND goal_c>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE verified_challenge_medal (
    week_start BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    theme_key VARCHAR(24) NOT NULL,
    PRIMARY KEY (week_start,player_uuid),
    KEY idx_ch_medal_owner (player_uuid,theme_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
