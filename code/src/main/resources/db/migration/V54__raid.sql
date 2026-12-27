-- Survival accounts are not backfilled. Only players opening the extraction desk get a profile.
CREATE TABLE raid_profile (
    player_uuid BINARY(16) NOT NULL,
    credits INT NOT NULL DEFAULT 0,
    revision BIGINT NOT NULL DEFAULT 0,
    last_exchange INT NOT NULL DEFAULT -1,
    loadout VARCHAR(128) NOT NULL DEFAULT '',
    active_run BINARY(16),
    departures INT NOT NULL DEFAULT 0,
    escapes INT NOT NULL DEFAULT 0,
    PRIMARY KEY (player_uuid),
    CONSTRAINT chk_raid_credits CHECK (credits >= 0),
    CONSTRAINT chk_raid_escapes CHECK (escapes >= 0 AND escapes <= departures)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE raid_stock (
    player_uuid BINARY(16) NOT NULL,
    sku VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity INT NOT NULL,
    found BIGINT NOT NULL,
    PRIMARY KEY (player_uuid,sku),
    CONSTRAINT chk_raid_stock CHECK (quantity >= 0 AND found >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE raid_run (
    run_id BINARY(16) NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    server_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    layout_seed BIGINT NOT NULL,
    theme VARCHAR(32) NOT NULL,
    party_size SMALLINT NOT NULL,
    contested BOOLEAN NOT NULL,
    kit VARCHAR(128) NOT NULL,
    phase VARCHAR(16) NOT NULL,
    earned INT NOT NULL DEFAULT 0,
    goods VARCHAR(1024) NOT NULL DEFAULT '',
    report VARCHAR(256) NOT NULL DEFAULT '',
    started_at DATETIME(6) NOT NULL,
    ended_at DATETIME(6),
    PRIMARY KEY (run_id,player_uuid),
    KEY ix_raid_history (player_uuid,started_at,run_id),
    KEY ix_raid_unfinished (server_id,phase)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE raid_order (
    request_id BINARY(16) NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    action_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    delta INT NOT NULL,
    balance_after INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (request_id),
    KEY ix_raid_order (player_uuid,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
