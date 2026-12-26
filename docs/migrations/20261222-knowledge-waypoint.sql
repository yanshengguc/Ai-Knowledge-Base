-- Custom user-defined jump waypoints and cross-document teleport links (MySQL 8.x).
-- Non-destructive incremental migration; safe to run multiple times.
CREATE TABLE IF NOT EXISTS knowledge_waypoint (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    knowledge_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    excerpt VARCHAR(600) NOT NULL,
    note VARCHAR(500) NULL,
    tag VARCHAR(32) NOT NULL DEFAULT 'concept',
    target_waypoint_id BIGINT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_waypoint_user_file (user_id, file_id, created_at),
    KEY idx_waypoint_user_knowledge (user_id, knowledge_id),
    KEY idx_waypoint_target (target_waypoint_id),
    CONSTRAINT fk_waypoint_user FOREIGN KEY (user_id) REFERENCES `user`(id) ON DELETE CASCADE,
    CONSTRAINT fk_waypoint_knowledge FOREIGN KEY (knowledge_id) REFERENCES knowledge(id) ON DELETE CASCADE,
    CONSTRAINT fk_waypoint_file FOREIGN KEY (file_id) REFERENCES knowledge_file(id) ON DELETE CASCADE,
    CONSTRAINT fk_waypoint_target FOREIGN KEY (target_waypoint_id) REFERENCES knowledge_waypoint(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
