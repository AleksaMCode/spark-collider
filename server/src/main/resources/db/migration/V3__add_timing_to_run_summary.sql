-- When each run completed, and how long the run itself took in milliseconds, measured by the
-- server. Runs recorded before this was measured have neither.
ALTER TABLE run_summary
    ADD COLUMN duration_ms  BIGINT CHECK (duration_ms >= 0),
    ADD COLUMN completed_at TIMESTAMPTZ;
