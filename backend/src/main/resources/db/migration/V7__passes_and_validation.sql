-- M3: digital passes, validation credentials and validation events (SPECIFICATION.md §5.4, §5.5, §8.1; plan D11-D13, D18).
-- Every row carries organization_id. Raw validation tokens are never stored: only the SHA-256 of a 256-bit random value.
-- No private keys or provider credentials live here (plan D15).

CREATE TABLE digital_pass (
    id                    uuid PRIMARY KEY,
    organization_id       uuid        NOT NULL REFERENCES organization (id),
    member_id             uuid        NOT NULL,
    -- Target wallet. The integration column says what actually sits behind it (FAKE until M4/M5).
    provider              text        NOT NULL CHECK (provider IN ('APPLE', 'GOOGLE')),
    integration           text        NOT NULL CHECK (length(integration) BETWEEN 1 AND 30),
    status                text        NOT NULL CHECK (status IN ('PENDING', 'ACTIVE', 'REVOKED', 'EXPIRED', 'ERROR')),
    -- Provider-specific stable identifiers (Apple serialNumber / Google object id). Immutable (plan §4 delta 4).
    serial_number         text        NOT NULL CHECK (length(serial_number) <= 200),
    provider_pass_id      text        CHECK (length(provider_pass_id) <= 200),
    issued_at             timestamptz NOT NULL,
    updated_at            timestamptz NOT NULL,
    revoked_at            timestamptz,
    last_provider_sync_at timestamptz,
    provider_error_code   text        CHECK (length(provider_error_code) <= 60),
    created_by            uuid        REFERENCES app_user (id),
    CONSTRAINT digital_pass_id_org_uq UNIQUE (id, organization_id),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX digital_pass_member_idx ON digital_pass (organization_id, member_id, issued_at DESC);
-- A member has at most one live pass per wallet: a double click or two concurrent claims cannot create two.
CREATE UNIQUE INDEX digital_pass_one_live_per_wallet_uq ON digital_pass (member_id, provider)
    WHERE status IN ('PENDING', 'ACTIVE', 'EXPIRED');
CREATE INDEX digital_pass_sync_idx ON digital_pass (status) WHERE status IN ('ACTIVE', 'EXPIRED');

CREATE TABLE validation_credential (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL,
    digital_pass_id uuid        NOT NULL,
    token_hash      bytea       NOT NULL UNIQUE,
    status          text        NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED')),
    created_at      timestamptz NOT NULL,
    expires_at      timestamptz,
    revoked_at      timestamptz,
    last_used_at    timestamptz,
    CONSTRAINT validation_credential_id_org_uq UNIQUE (id, organization_id),
    FOREIGN KEY (digital_pass_id, organization_id) REFERENCES digital_pass (id, organization_id)
);
CREATE INDEX validation_credential_pass_idx ON validation_credential (organization_id, digital_pass_id);
-- One usable credential per pass at a time (rotation revokes the previous one).
CREATE UNIQUE INDEX validation_credential_one_active_per_pass_uq ON validation_credential (digital_pass_id)
    WHERE status = 'ACTIVE';

-- No client address, no user agent, no token: partner staff are not tracked (spec §5.5).
CREATE TABLE validation_event (
    id                       uuid PRIMARY KEY,
    seq                      bigint GENERATED ALWAYS AS IDENTITY,
    organization_id          uuid        NOT NULL,
    member_id                uuid        NOT NULL,
    digital_pass_id          uuid        NOT NULL,
    validation_credential_id uuid        NOT NULL,
    result                   text        NOT NULL CHECK (result IN ('VALID', 'MEMBERSHIP_INACTIVE', 'CARD_REVOKED', 'CARD_INVALID')),
    created_at               timestamptz NOT NULL,
    FOREIGN KEY (digital_pass_id, organization_id) REFERENCES digital_pass (id, organization_id),
    FOREIGN KEY (validation_credential_id, organization_id) REFERENCES validation_credential (id, organization_id),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX validation_event_member_idx ON validation_event (organization_id, member_id, seq DESC);
