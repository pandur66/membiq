-- M1: organisations, administrator users, memberships, password reset and MFA (SPECIFICATION.md §5.1, §5.2, §8.1).
-- Entity IDs are UUIDs, timestamps are timestamptz.

CREATE TABLE organization (
    id                    uuid PRIMARY KEY,
    name                  text        NOT NULL CHECK (length(name) BETWEEN 1 AND 120),
    legal_name            text        CHECK (length(legal_name) <= 200),
    slug                  text        NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    logo_asset_id         uuid,
    primary_color         text        NOT NULL DEFAULT '#0B6E69' CHECK (primary_color ~ '^#[0-9A-Fa-f]{6}$'),
    contact_email         text,
    website_url           text,
    partner_directory_url text,
    timezone              text        NOT NULL DEFAULT 'Europe/Lisbon',
    status                text        NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at            timestamptz NOT NULL DEFAULT now(),
    updated_at            timestamptz NOT NULL DEFAULT now()
);

-- Email is a login identifier, not the identity key (plan D6): the key is the UUID.
CREATE TABLE app_user (
    id              uuid PRIMARY KEY,
    email           text        NOT NULL,
    password_hash   text        NOT NULL,
    display_name    text        NOT NULL CHECK (length(display_name) BETWEEN 1 AND 120),
    status          text        NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    mfa_enabled     boolean     NOT NULL DEFAULT false,
    failed_attempts integer     NOT NULL DEFAULT 0,
    locked_until    timestamptz,
    -- Bumped on password reset, MFA reset and disabling: sessions holding an older version are rejected.
    session_version integer     NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    last_login_at   timestamptz
);
CREATE UNIQUE INDEX app_user_email_lower_uq ON app_user (lower(email));

-- M1 simplification (ADR 0009): a user belongs to exactly one organisation, so the organisation
-- context resolved from the membership is unambiguous.
CREATE TABLE organization_user (
    id              uuid PRIMARY KEY,
    organization_id uuid        NOT NULL REFERENCES organization (id),
    user_id         uuid        NOT NULL REFERENCES app_user (id),
    role            text        NOT NULL CHECK (role IN ('OWNER', 'ADMIN')),
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT organization_user_org_user_uq UNIQUE (organization_id, user_id),
    CONSTRAINT organization_user_user_uq UNIQUE (user_id)
);
CREATE INDEX organization_user_org_idx ON organization_user (organization_id);

-- Only the SHA-256 of the (256-bit random) token is stored.
CREATE TABLE password_reset_token (
    id         uuid PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash bytea       NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX password_reset_token_user_idx ON password_reset_token (user_id);

-- TOTP secret encrypted at rest (AES-256-GCM, iv || ciphertext). confirmed_at is null during enrolment.
CREATE TABLE mfa_totp (
    user_id          uuid PRIMARY KEY REFERENCES app_user (id) ON DELETE CASCADE,
    secret_encrypted bytea       NOT NULL,
    confirmed_at     timestamptz,
    last_used_step   bigint      NOT NULL DEFAULT 0,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE mfa_recovery_code (
    id         uuid PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    code_hash  text        NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX mfa_recovery_code_user_idx ON mfa_recovery_code (user_id);
