-- Broadcasts share one immutable letter. Read and filing state belongs to each reader.
CREATE TABLE post_letter (
    letter_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_key VARCHAR(180) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    category VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sender_uuid BINARY(16) NULL,
    sender_name VARCHAR(32) NOT NULL,
    receiver_uuid BINARY(16) NULL,
    receiver_name VARCHAR(16) NOT NULL,
    subject VARCHAR(64) NOT NULL,
    message VARCHAR(512) NOT NULL,
    destination VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    posted_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_post_source (source_key),
    KEY ix_post_receiver (receiver_uuid,letter_id),
    KEY ix_post_sender (sender_uuid,letter_id),
    KEY ix_post_kind (receiver_uuid,category,letter_id),
    CONSTRAINT chk_personal_mail CHECK (category<>'letter' OR
        (sender_uuid IS NOT NULL AND receiver_uuid IS NOT NULL AND sender_uuid<>receiver_uuid AND destination=''))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE post_receipt (
    player_uuid BINARY(16) NOT NULL,
    letter_id BIGINT NOT NULL,
    filed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (player_uuid,letter_id),
    KEY ix_post_filed (player_uuid,filed,letter_id),
    CONSTRAINT fk_post_letter FOREIGN KEY (letter_id) REFERENCES post_letter(letter_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE post_preference (
    player_uuid BINARY(16) NOT NULL PRIMARY KEY,
    accept_letters BOOLEAN NOT NULL DEFAULT TRUE,
    last_sent BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
