-- Add optimistic-lock version to sessions without changing existing rows.
ALTER TABLE sessions ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 1;
