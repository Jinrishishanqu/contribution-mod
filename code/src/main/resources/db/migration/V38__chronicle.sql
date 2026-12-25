CREATE TABLE community_event (
    event_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_key VARCHAR(80) NOT NULL UNIQUE,
    category VARCHAR(16) NOT NULL,
    occurred_at BIGINT NOT NULL,
    headline VARCHAR(48) NOT NULL,
    narrative VARCHAR(240) NOT NULL,
    landmark_id BIGINT NOT NULL DEFAULT 0,
    author_name VARCHAR(16) NOT NULL,
    revision INT NOT NULL DEFAULT 0,
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    KEY idx_event_feed (hidden,occurred_at,event_id),
    KEY idx_event_category (category,hidden,occurred_at,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE community_ticket (
    player_uuid BINARY(16) NOT NULL,
    event_id BIGINT NOT NULL,
    signature VARCHAR(16) NOT NULL,
    PRIMARY KEY (player_uuid,event_id),
    KEY idx_ticket_event (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
