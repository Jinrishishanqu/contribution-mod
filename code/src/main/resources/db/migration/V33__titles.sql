-- Shop titles remain in player_cosmetic. Other equipped titles are preferences,
-- never proof of ownership. Eligibility is checked whenever a title is shown.
CREATE TABLE player_title_equipment (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    title_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE player_title_grant (
    player_uuid BINARY(16) NOT NULL,
    title_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (player_uuid, title_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
