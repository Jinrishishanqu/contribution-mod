-- Registry metadata only. No references to live chunks or player inventory.
CREATE TABLE landmark (
    landmark_id BIGINT NOT NULL AUTO_INCREMENT,
    creation_token BINARY(16) NOT NULL,
    owner_uuid BINARY(16) NOT NULL,
    last_editor_uuid BINARY(16) NOT NULL,
    revision BIGINT NOT NULL,
    archived INT NOT NULL DEFAULT 0,
    name VARCHAR(40) NOT NULL,
    facility_type VARCHAR(24) NOT NULL,
    visit_status VARCHAR(24) NOT NULL,
    server_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    dimension_id VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    block_x INT NOT NULL,
    block_y INT NOT NULL,
    block_z INT NOT NULL,
    completed_at BIGINT NOT NULL,
    builders VARCHAR(64) NOT NULL,
    designers VARCHAR(64) NOT NULL,
    introduction VARCHAR(90) NOT NULL,
    instructions VARCHAR(90) NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (landmark_id),
    UNIQUE KEY uq_landmark_token (creation_token),
    KEY ix_landmark_list (archived,updated_at,landmark_id),
    KEY ix_landmark_server (server_id,archived,updated_at),
    KEY ix_landmark_owner (owner_uuid,archived),
    KEY ix_landmark_last (last_editor_uuid),
    CONSTRAINT chk_landmark_state CHECK (archived BETWEEN 0 AND 2 AND revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Only granted editors can modify a record. Credits are independent display text.
CREATE TABLE landmark_editor (
    landmark_id BIGINT NOT NULL,
    player_uuid BINARY(16) NOT NULL,
    PRIMARY KEY (landmark_id,player_uuid),
    KEY ix_landmark_member (player_uuid,landmark_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
