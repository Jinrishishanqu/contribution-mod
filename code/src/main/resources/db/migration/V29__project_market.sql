-- One immutable issue per announcement. Keep retired issue IDs for ledger and cost basis.
CREATE TABLE stock_project (
    notice_hour BIGINT NOT NULL PRIMARY KEY,
    project_key VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    stock_id BIGINT NULL,
    close_hour BIGINT NULL,
    phase VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    UNIQUE KEY uq_stock_project_issue (stock_id),
    KEY idx_project_phase (phase, notice_hour),
    KEY idx_project_history (project_key, close_hour),
    CONSTRAINT chk_project_phase CHECK (
        (phase='PREVIEW' AND stock_id IS NULL AND close_hour IS NULL)
        OR (phase='ACTIVE' AND stock_id IS NOT NULL AND close_hour IS NULL)
        OR (phase IN ('RETIRING','CLOSED') AND stock_id IS NOT NULL AND close_hour IS NOT NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
