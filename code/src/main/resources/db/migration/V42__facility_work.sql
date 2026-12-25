-- A pending recipient is cleared only after delivery to a connected player.
CREATE TABLE facility_repair (
    repair_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    landmark_id BIGINT NOT NULL,
    reporter_uuid BINARY(16) NOT NULL,
    assignee_uuid BINARY(16) NOT NULL,
    issue VARCHAR(120) NOT NULL,
    opened_at BIGINT NOT NULL,
    closed_at BIGINT NULL,
    notify_uuid BINARY(16) NULL,
    KEY ix_repair_facility (landmark_id, repair_id),
    KEY ix_repair_reporter (reporter_uuid, repair_id),
    KEY ix_repair_assignee (assignee_uuid, closed_at, repair_id),
    KEY ix_repair_pending (notify_uuid, repair_id),
    CONSTRAINT fk_repair_facility FOREIGN KEY (landmark_id) REFERENCES landmark(landmark_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE facility_bulletin (
    bulletin_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    landmark_id BIGINT NULL,
    repair_id BIGINT NULL,
    actor_uuid BINARY(16) NOT NULL,
    bulletin_kind VARCHAR(8) NOT NULL,
    message VARCHAR(120) NULL,
    posted_at BIGINT NOT NULL,
    KEY ix_bulletin_facility (landmark_id),
    KEY ix_bulletin_author (actor_uuid, bulletin_kind, posted_at),
    UNIQUE KEY uq_bulletin_transition (repair_id, bulletin_kind),
    CONSTRAINT fk_bulletin_facility FOREIGN KEY (landmark_id) REFERENCES landmark(landmark_id) ON DELETE CASCADE,
    CONSTRAINT chk_bulletin_link CHECK (
        (bulletin_kind='POST' AND repair_id IS NULL)
        OR (bulletin_kind IN ('OPEN','DONE') AND repair_id IS NOT NULL AND message IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
