-- Baseline migration (Milestone 0).
-- Intentionally contains no business tables: those arrive with their own code and tests (M1+).
-- Entity IDs are UUIDs and timestamps are timestamptz (SPECIFICATION.md §8); no extension is required for that.
CREATE TABLE platform_info (
    key        text PRIMARY KEY,
    value      text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO platform_info (key, value) VALUES ('schema_baseline', 'M0');
