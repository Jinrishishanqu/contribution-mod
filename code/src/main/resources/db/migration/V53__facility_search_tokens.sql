-- A derived, language-independent index of the terms that players entered.
CREATE TABLE facility_search_token (
    landmark_id BIGINT NOT NULL,
    field_kind SMALLINT NOT NULL,
    term VARCHAR(264) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (landmark_id, field_kind, term),
    KEY ix_facility_search_term (term,field_kind,landmark_id),
    CONSTRAINT fk_material_facility FOREIGN KEY (landmark_id)
        REFERENCES landmark(landmark_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO facility_search_token(landmark_id,field_kind,term)
    SELECT landmark_id,-1,'' FROM landmark;
