-- Group activities use real UTC seconds and never affect the contribution ledger.
CREATE TABLE server_event (
    event_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    creation_token BINARY(16) NOT NULL,
    creator_uuid BINARY(16) NOT NULL,
    creator_name VARCHAR(16) NOT NULL,
    title VARCHAR(32) NOT NULL,
    description VARCHAR(96) NOT NULL,
    starts_at BIGINT NOT NULL,
    ends_at BIGINT NOT NULL,
    capacity INT NOT NULL,
    revision BIGINT NOT NULL,
    landmark_id BIGINT NULL,
    server_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    dimension_id VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    block_x INT NOT NULL,
    block_y INT NOT NULL,
    block_z INT NOT NULL,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    recorded BOOLEAN NOT NULL DEFAULT FALSE,
    next_action BIGINT NULL,
    UNIQUE KEY uq_event_creation (creation_token),
    KEY ix_event_owner (creator_uuid),
    KEY ix_event_facility (landmark_id),
    KEY ix_event_start (cancelled, starts_at, event_id),
    KEY ix_event_end (ends_at, event_id),
    KEY ix_event_due (next_action, event_id),
    CONSTRAINT fk_event_facility FOREIGN KEY (landmark_id) REFERENCES landmark(landmark_id) ON DELETE SET NULL,
    CONSTRAINT chk_event_span CHECK (starts_at<ends_at AND ends_at-starts_at<=604800),
    CONSTRAINT chk_event_capacity CHECK (capacity BETWEEN 1 AND 64 AND revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE server_event_guest (
    event_id BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    joined_at BIGINT NOT NULL,
    checked_at BIGINT NULL,
    PRIMARY KEY (event_id,player_uuid),
    KEY ix_event_participant (player_uuid,event_id),
    CONSTRAINT fk_event_guest FOREIGN KEY (event_id) REFERENCES server_event(event_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
