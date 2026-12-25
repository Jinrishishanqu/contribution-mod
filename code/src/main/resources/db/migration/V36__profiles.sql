-- Existing players start with an empty public wall and a private collection.
CREATE TABLE profile_settings (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    tagline VARCHAR(64) NOT NULL DEFAULT '',
    public_collection BOOLEAN NOT NULL DEFAULT FALSE,
    accept_posts BOOLEAN NOT NULL DEFAULT TRUE,
    muted BOOLEAN NOT NULL DEFAULT FALSE,
    last_post BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE profile_reaction (
    owner_uuid BINARY(16) NOT NULL,
    visitor_uuid BINARY(16) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    PRIMARY KEY (owner_uuid, visitor_uuid),
    KEY idx_profile_reaction_visitor (visitor_uuid),
    CONSTRAINT chk_profile_reaction_kind CHECK (kind IN ('like','dislike','question')),
    CONSTRAINT chk_profile_reaction_actor CHECK (owner_uuid<>visitor_uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE profile_post (
    post_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_uuid BINARY(16) NOT NULL,
    author_uuid BINARY(16) NOT NULL,
    message VARCHAR(120) NOT NULL,
    posted_at BIGINT NOT NULL,
    KEY idx_profile_post_owner (owner_uuid, post_id),
    KEY idx_profile_post_author (author_uuid),
    CONSTRAINT chk_profile_post_actor CHECK (owner_uuid<>author_uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

