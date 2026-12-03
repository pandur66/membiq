-- M1: members and membership events (SPECIFICATION.md §5.3, §8.1). Every row carries organization_id.

CREATE TABLE member (
    id                uuid PRIMARY KEY,
    organization_id   uuid        NOT NULL REFERENCES organization (id),
    membership_number text        NOT NULL CHECK (length(membership_number) BETWEEN 1 AND 64),
    first_name        text        NOT NULL CHECK (length(first_name) BETWEEN 1 AND 120),
    last_name         text        NOT NULL CHECK (length(last_name) BETWEEN 1 AND 120),
    -- Not unique: family/shared addresses exist (plan D7).
    email             text,
    status            text        NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'EXPIRED', 'TERMINATED')),
    valid_from        date,
    valid_until       date,
    external_reference text       CHECK (length(external_reference) <= 120),
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid        REFERENCES app_user (id),
    updated_by        uuid        REFERENCES app_user (id),
    CONSTRAINT member_org_number_uq UNIQUE (organization_id, membership_number),
    -- Lets child tables reference (id, organization_id) so a row can never point at another tenant's member.
    CONSTRAINT member_id_org_uq UNIQUE (id, organization_id),
    CONSTRAINT member_validity_order CHECK (valid_from IS NULL OR valid_until IS NULL OR valid_from <= valid_until)
);
CREATE INDEX member_org_status_idx ON member (organization_id, status);
CREATE INDEX member_org_last_name_idx ON member (organization_id, lower(last_name), lower(first_name));

CREATE TABLE membership_event (
    id              uuid PRIMARY KEY,
    -- Insertion order: timestamps can tie, so history is ordered by this sequence.
    seq             bigint GENERATED ALWAYS AS IDENTITY,
    organization_id uuid        NOT NULL,
    member_id       uuid        NOT NULL,
    event_type      text        NOT NULL CHECK (event_type IN ('MEMBER_CREATED', 'STATUS_CHANGED')),
    previous_status text,
    new_status      text        NOT NULL,
    reason          text        CHECK (length(reason) <= 500),
    performed_by    uuid        REFERENCES app_user (id),
    created_at      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (member_id, organization_id) REFERENCES member (id, organization_id)
);
CREATE INDEX membership_event_member_idx ON membership_event (organization_id, member_id, seq);
