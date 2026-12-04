-- M2: member invitations, claim sessions, outbox and email delivery history
-- (SPECIFICATION.md §4.3, §5.6, §6.6, §8.1; plan D9, D10). Every row carries organization_id.
-- Raw tokens are never stored: only SHA-256 hashes of 256-bit random values.

-- Created by the outbox worker at send time, because the raw token must only live in the email.
-- EXPIRED is derived (PENDING and expires_at in the past); the value is allowed for a future cleanup job.
CREATE TABLE invitation (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    member_id       uuid        NOT NULL,
    token_hash      bytea       NOT NULL UNIQUE,
    status          text        NOT NULL CHECK (status IN ('PENDING', 'CONSUMED', 'EXPIRED', 'REVOKED')),
    source          text        NOT NULL CHECK (source IN ('ADMIN', 'MEMBER_REQUEST')),
    expires_at      timestamptz NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    consumed_at     timestamptz,
    revoked_at      timestamptz,
    created_by      uuid        REFERENCES app_user (id),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX invitation_member_idx ON invitation (organization_id, member_id, created_at DESC);
-- At most one usable link per member at any time.
CREATE UNIQUE INDEX invitation_one_pending_per_member_uq ON invitation (member_id) WHERE status = 'PENDING';

-- Short-lived session created when an invitation is consumed (plan D9). The cookie value is a random token; only its hash is stored.
CREATE TABLE claim_session (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    member_id       uuid        NOT NULL,
    invitation_id   uuid        NOT NULL REFERENCES invitation (id),
    token_hash      bytea       NOT NULL UNIQUE,
    expires_at      timestamptz NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX claim_session_expires_idx ON claim_session (expires_at);

-- PostgreSQL-backed outbox (spec §6.6). The payload holds references only (no tokens, no email addresses).
CREATE TABLE outbox_job (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    job_type        text        NOT NULL CHECK (job_type IN ('MEMBER_INVITATION_EMAIL')),
    deduplication_key text      NOT NULL,
    member_id       uuid        NOT NULL,
    payload         jsonb       NOT NULL DEFAULT '{}'::jsonb,
    status          text        NOT NULL CHECK (status IN ('QUEUED', 'PROCESSING', 'COMPLETED', 'FAILED')),
    attempt_count   integer     NOT NULL DEFAULT 0,
    available_at    timestamptz NOT NULL,
    locked_at       timestamptz,
    completed_at    timestamptz,
    last_error_code text,
    requested_by    uuid        REFERENCES app_user (id),
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT outbox_job_dedup_uq UNIQUE (organization_id, deduplication_key),
    CONSTRAINT outbox_job_id_org_uq UNIQUE (id, organization_id),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
-- A member never has two jobs of one type in flight (repeated requests must not send duplicate emails, spec §6.7).
CREATE UNIQUE INDEX outbox_job_active_per_member_uq ON outbox_job (organization_id, member_id, job_type)
    WHERE status IN ('QUEUED', 'PROCESSING');
CREATE INDEX outbox_job_claim_idx ON outbox_job (available_at) WHERE status IN ('QUEUED', 'PROCESSING');
CREATE INDEX outbox_job_org_created_idx ON outbox_job (organization_id, created_at DESC);

-- One row per delivery attempt. The recipient address is deliberately not stored (it is the member's email).
CREATE TABLE email_delivery (
    id                  uuid PRIMARY KEY,
    seq                 bigint GENERATED ALWAYS AS IDENTITY,
    organization_id     uuid        NOT NULL,
    outbox_job_id       uuid        NOT NULL,
    member_id           uuid        NOT NULL,
    template            text        NOT NULL CHECK (template IN ('MEMBER_INVITATION', 'MEMBER_NEW_LINK')),
    attempt_no          integer     NOT NULL,
    outcome             text        NOT NULL CHECK (outcome IN ('SENT', 'FAILED_TRANSIENT', 'FAILED_PERMANENT')),
    provider_message_id text        CHECK (length(provider_message_id) <= 200),
    error_code          text        CHECK (length(error_code) <= 60),
    created_at          timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (outbox_job_id, organization_id) REFERENCES outbox_job (id, organization_id),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX email_delivery_job_idx ON email_delivery (organization_id, outbox_job_id, seq);
