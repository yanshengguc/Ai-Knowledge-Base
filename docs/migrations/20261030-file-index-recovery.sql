-- Optional INDEX-03 recovery; apply explicitly after failure_stage migration and backup.
-- Nullable only: historical PROCESSING sources must never be guessed or backfilled.
ALTER TABLE knowledge_file
 ADD COLUMN operation_kind VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'RETRY_INDEX for saved-chunk retry only',
 ADD COLUMN claim_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'Server-only worker UUID fence',
 ADD COLUMN claim_until DATETIME(6) NULL COMMENT 'DB lease; expired claims require explicit recovery';
