-- Apply explicitly after backup; historical NULL stages are deliberately not backfilled.
ALTER TABLE knowledge_file ADD COLUMN failure_stage VARCHAR(32) NULL COMMENT 'INDEX/INDEX_REPLACEMENT/CLEANUP/UNKNOWN; NULL is unclassified';
