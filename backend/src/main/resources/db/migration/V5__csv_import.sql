-- M2: CSV import in two phases (SPECIFICATION.md §4.2, §8.1, §9.4). Every row carries organization_id.
-- The uploaded file itself is never stored. The accepted rows are staged (import_row) only between preview and
-- commit, and are deleted on commit or when the job expires.

CREATE TABLE import_job (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    created_by      uuid        REFERENCES app_user (id),
    filename        text        NOT NULL CHECK (length(filename) <= 200),
    mode            text        NOT NULL CHECK (mode IN ('CREATE_ONLY', 'UPDATE_MATCHING')),
    status          text        NOT NULL CHECK (status IN ('PREVIEWED', 'COMMITTING', 'COMPLETED', 'FAILED')),
    total_rows      integer     NOT NULL,
    accepted_rows   integer     NOT NULL,
    rejected_rows   integer     NOT NULL,
    -- Counts, row errors and warnings (row number, field, stable code, message). No member data.
    result_summary  jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at      timestamptz NOT NULL DEFAULT now(),
    expires_at      timestamptz NOT NULL,
    completed_at    timestamptz,
    CONSTRAINT import_job_id_org_uq UNIQUE (id, organization_id)
);
CREATE INDEX import_job_org_created_idx ON import_job (organization_id, created_at DESC);

CREATE TABLE import_row (
    job_id             uuid        NOT NULL,
    organization_id    uuid        NOT NULL,
    row_number         integer     NOT NULL,
    action             text        NOT NULL CHECK (action IN ('CREATE', 'UPDATE', 'UNCHANGED')),
    membership_number  text        NOT NULL,
    first_name         text        NOT NULL,
    last_name          text        NOT NULL,
    email              text        NOT NULL,
    status             text        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'EXPIRED', 'TERMINATED')),
    valid_until        date,
    external_reference text,
    -- Row without a status cell: imported as ACTIVE only with the administrator's explicit confirmation (plan D8).
    defaulted_status   boolean     NOT NULL DEFAULT false,
    target_member_id   uuid,
    -- Detects members edited between preview and commit.
    target_updated_at  timestamptz,
    changed_fields     text[]      NOT NULL DEFAULT '{}',
    PRIMARY KEY (job_id, row_number),
    FOREIGN KEY (job_id, organization_id) REFERENCES import_job (id, organization_id) ON DELETE CASCADE
);
