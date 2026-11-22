-- Optional durable mode only. Apply explicitly to a reviewed database; no legacy-vector import or user CASCADE.
CREATE TABLE IF NOT EXISTS durable_memory (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 user_id BIGINT NOT NULL,
 content TEXT NULL,
 content_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 live_marker TINYINT NULL DEFAULT 1,
 sync_state VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
 created_at DATETIME(6) NOT NULL,
 expires_at DATETIME(6) NULL,
 deleted_at DATETIME(6) NULL,
 deleted_reason VARCHAR(32) NULL,
 claim_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 claim_until DATETIME(6) NULL,
 attempt_count INT NOT NULL DEFAULT 0,
 last_error VARCHAR(500) NULL,
 updated_at DATETIME(6) NOT NULL,
 UNIQUE KEY uk_durable_live(user_id,content_hash,live_marker),
 INDEX idx_durable_user_live(user_id,live_marker,created_at,id),
 INDEX idx_durable_sync(sync_state,updated_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
