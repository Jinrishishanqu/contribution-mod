-- A single manual per facility, edited in short independent forms.
CREATE TABLE facility_manual (
    landmark_id BIGINT NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL,
    editor_uuid BINARY(16) NOT NULL,
    updated_at BIGINT NOT NULL,
    products VARCHAR(62) NOT NULL DEFAULT '',
    byproducts VARCHAR(40) NOT NULL DEFAULT '',
    materials VARCHAR(50) NOT NULL DEFAULT '',
    rate_text VARCHAR(26) NOT NULL DEFAULT '',
    place_server VARCHAR(64) NOT NULL DEFAULT '',
    place_dimension VARCHAR(256) NOT NULL DEFAULT '',
    entrance VARCHAR(30) NOT NULL DEFAULT '',
    controls VARCHAR(30) NOT NULL DEFAULT '',
    waiting VARCHAR(30) NOT NULL DEFAULT '',
    pickup VARCHAR(30) NOT NULL DEFAULT '',
    turn_on VARCHAR(88) NOT NULL DEFAULT '',
    turn_off VARCHAR(88) NOT NULL DEFAULT '',
    precautions VARCHAR(88) NOT NULL DEFAULT '',
    dependencies VARCHAR(86) NOT NULL DEFAULT '',
    KEY ix_manual_editor (editor_uuid),
    CONSTRAINT fk_manual_facility FOREIGN KEY (landmark_id)
        REFERENCES landmark(landmark_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE facility_note (
    note_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    landmark_id BIGINT NOT NULL,
    author_uuid BINARY(16) NOT NULL,
    posted_at BIGINT NOT NULL,
    message VARCHAR(168) NOT NULL,
    KEY ix_note_facility (landmark_id,note_id),
    KEY ix_note_author (author_uuid,posted_at),
    CONSTRAINT fk_note_facility FOREIGN KEY (landmark_id)
        REFERENCES landmark(landmark_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
