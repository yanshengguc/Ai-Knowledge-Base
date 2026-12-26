-- Optional SM-2 spaced repetition schedule per learning record; MySQL 8.x.
-- Non-destructive incremental migration; safe to run multiple times AFTER learning_record migration.
CREATE TABLE IF NOT EXISTS learning_review_schedule (
    record_id BIGINT NOT NULL PRIMARY KEY,
    ease_factor DECIMAL(4,2) NOT NULL DEFAULT 2.50,
    interval_days INT NOT NULL DEFAULT 1,
    repetitions INT NOT NULL DEFAULT 0,
    last_rating VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    next_review_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_review_schedule_next (next_review_at, record_id),
    CONSTRAINT fk_review_schedule_record FOREIGN KEY (record_id) REFERENCES learning_record(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
