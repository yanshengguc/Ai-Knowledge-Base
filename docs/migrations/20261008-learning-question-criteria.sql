-- Opt-in migration in the verified target database. Does not alter existing learning records.
CREATE TABLE IF NOT EXISTS learning_question_criteria (
    record_id BIGINT NOT NULL,
    criteria JSON NOT NULL,
    PRIMARY KEY (record_id),
    CONSTRAINT fk_learning_criteria_record FOREIGN KEY (record_id)
        REFERENCES learning_record(id) ON DELETE CASCADE
) ENGINE=InnoDB;
