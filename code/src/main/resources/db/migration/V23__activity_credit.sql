-- Legacy development continues to power prosperity. Mark only post-cutover additions
-- so an old journal recovered after upgrading still pays its original share.
ALTER TABLE player_industry_stats ADD COLUMN activity_development BIGINT NOT NULL DEFAULT 0;

ALTER TABLE player_development_reward ADD COLUMN legacy_paid BIGINT NOT NULL DEFAULT 0;
UPDATE player_development_reward SET legacy_paid=paid_contribution;

-- One bounded, versioned player record, never one database write per broken block.
CREATE TABLE player_activity_credit (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    earned_units BIGINT NOT NULL DEFAULT 0,
    detail MEDIUMBLOB,
    CONSTRAINT chk_activity_units CHECK (earned_units >= 0)
);
