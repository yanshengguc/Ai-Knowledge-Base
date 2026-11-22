-- Optional same-question reanswers, MySQL 8.x. Select the local target explicitly before applying.
-- Requires the independently verified learning_record table. No USE, ALTER or destructive rollback.
CREATE TABLE IF NOT EXISTS learning_answer_attempt (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    record_id BIGINT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    answer TEXT NOT NULL COMMENT 'Exact reanswer, immutable; does not replace the first answer',
    answered_after_reveal BOOLEAN NOT NULL COMMENT 'Server explanation request state at this save',
    answered_at DATETIME NOT NULL,
    UNIQUE KEY uq_learning_attempt_request (record_id, request_id),
    INDEX idx_learning_attempt_time (record_id, answered_at, id),
    CONSTRAINT fk_learning_attempt_record FOREIGN KEY (record_id) REFERENCES learning_record(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
