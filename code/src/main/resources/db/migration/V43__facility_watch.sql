-- Each configured facility has a single revisioned box. History is removed only with the facility.
CREATE TABLE facility_watch (
    landmark_id BIGINT NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL,
    enabled INT NOT NULL,
    server_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    dimension_id VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    min_x INT NOT NULL, min_y INT NOT NULL, min_z INT NOT NULL,
    max_x INT NOT NULL, max_y INT NOT NULL, max_z INT NOT NULL,
    changed_ms BIGINT NOT NULL,
    KEY ix_watch_server (server_id,enabled),
    CONSTRAINT fk_watch_landmark FOREIGN KEY (landmark_id) REFERENCES landmark(landmark_id) ON DELETE CASCADE,
    CONSTRAINT chk_watch_box CHECK (enabled IN (0,1) AND revision>0
        AND max_x-min_x BETWEEN 0 AND 15 AND max_y-min_y BETWEEN 0 AND 15 AND max_z-min_z BETWEEN 0 AND 15
        AND (max_x-min_x+1)*(max_y-min_y+1)*(max_z-min_z+1)<=256)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE facility_watch_log (
    event_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    landmark_id BIGINT NOT NULL,
    watch_rev BIGINT NOT NULL,
    happened_ms BIGINT NOT NULL,
    category VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_name VARCHAR(64) NOT NULL,
    location_text VARCHAR(448) NOT NULL,
    old_state VARCHAR(1024) NOT NULL,
    new_state VARCHAR(1024) NOT NULL,
    batch_id BINARY(16) NOT NULL,
    entry_index INT NOT NULL,
    UNIQUE KEY uq_watch_entry (batch_id,entry_index),
    KEY ix_watch_log (landmark_id,happened_ms,event_id),
    KEY ix_watch_category (landmark_id,category,happened_ms,event_id),
    CONSTRAINT fk_watch_log_landmark FOREIGN KEY (landmark_id) REFERENCES landmark(landmark_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
