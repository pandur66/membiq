-- M1: audit events (SPECIFICATION.md §8.1) and organisation logo assets (§5.1).

-- metadata is allowlisted and minimised by AuditService; never passwords, tokens or unnecessary personal data.
CREATE TABLE audit_event (
    id              uuid PRIMARY KEY,
    -- Insertion order: timestamps can tie, so the trail is ordered by this sequence.
    seq             bigint GENERATED ALWAYS AS IDENTITY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    actor_user_id   uuid        REFERENCES app_user (id),
    action          text        NOT NULL,
    entity_type     text        NOT NULL,
    entity_id       uuid        NOT NULL,
    metadata        jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_event_org_seq_idx ON audit_event (organization_id, seq DESC);

-- Logos are re-encoded server-side and addressed by asset id only (no storage paths are exposed).
CREATE TABLE organization_asset (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    content_type    text        NOT NULL CHECK (content_type = 'image/png'),
    data            bytea       NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX organization_asset_org_idx ON organization_asset (organization_id);
ALTER TABLE organization
    ADD CONSTRAINT organization_logo_fk FOREIGN KEY (logo_asset_id) REFERENCES organization_asset (id);
