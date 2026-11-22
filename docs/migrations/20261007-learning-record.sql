-- Optional learning records migration, MySQL 8.x. Apply only to an explicitly selected database.
-- No USE / CREATE DATABASE / destructive rollback; do not rerun the entire docs/schema.sql.
-- Keep LEARNING_RECORDS_ENABLED=false until this table and both CASCADE foreign keys are verified.
CREATE TABLE IF NOT EXISTS learning_record (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    original_node_id BIGINT NOT NULL COMMENT 'Snapshot only: no FK, survives outline rebuild',
    chapter_title VARCHAR(500) NOT NULL,
    question TEXT NOT NULL,
    reference_answer TEXT NOT NULL,
    sources_snapshot JSON NOT NULL COMMENT 'Original IDs/index/text/SHA-256; no chunk FK',
    source_hash CHAR(64) NOT NULL,
    answer TEXT NULL COMMENT 'Exact first answer, never overwritten',
    reference_revealed BOOLEAN NOT NULL DEFAULT FALSE,
    answered_after_reveal BOOLEAN NULL COMMENT 'Server reveal state when answer saved, not a mastery score',
    prompt_version VARCHAR(64) NOT NULL,
    generation_model VARCHAR(128) NOT NULL,
    generated_at DATETIME NOT NULL,
    answered_at DATETIME NULL,
    INDEX idx_learning_record_user_time (user_id, generated_at, id),
    INDEX idx_learning_record_user_file_time (user_id, file_id, generated_at, id),
    CONSTRAINT fk_learning_record_user FOREIGN KEY (user_id) REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT fk_learning_record_file FOREIGN KEY (file_id) REFERENCES knowledge_file(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
