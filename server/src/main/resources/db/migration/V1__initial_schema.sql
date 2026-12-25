CREATE TABLE seller (
    id            uuid         PRIMARY KEY,
    business_name varchar(80)  NOT NULL,
    email         varchar(254) NOT NULL UNIQUE,
    password_hash text         NOT NULL,
    created_at    timestamptz  NOT NULL,
    -- Grows with every change. Incrementing it locks the row, so changes from one seller commit in
    -- order and the app never skips one while syncing.
    revision      bigint       NOT NULL
);

-- Only the token hash is stored: a copy of the database cannot be used to sign in.
CREATE TABLE session (
    token_hash text        PRIMARY KEY,
    seller_id  uuid        NOT NULL REFERENCES seller ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);
CREATE INDEX session_seller_idx ON session (seller_id);

-- The id is only unique per seller: the initial catalog uses the same ids for everyone.
CREATE TABLE deposit_type (
    seller_id        uuid        NOT NULL REFERENCES seller ON DELETE CASCADE,
    id               uuid        NOT NULL,
    name             varchar(80) NOT NULL,
    category         varchar(20) NOT NULL,
    amount_cents     bigint      NOT NULL CHECK (amount_cents > 0),
    active           boolean     NOT NULL,
    photo_updated_at timestamptz,
    revision         bigint      NOT NULL,
    PRIMARY KEY (seller_id, id)
);
CREATE INDEX deposit_type_revision_idx ON deposit_type (seller_id, revision);

CREATE TABLE deposit_type_photo (
    seller_id       uuid        NOT NULL,
    deposit_type_id uuid        NOT NULL,
    content_type    varchar(20) NOT NULL,
    content         bytea       NOT NULL,
    PRIMARY KEY (seller_id, deposit_type_id),
    FOREIGN KEY (seller_id, deposit_type_id) REFERENCES deposit_type ON DELETE CASCADE
);

CREATE TABLE receipt (
    id         uuid        PRIMARY KEY,
    seller_id  uuid        NOT NULL REFERENCES seller ON DELETE CASCADE,
    code       varchar(9)  NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz,
    revision   bigint      NOT NULL,
    UNIQUE (seller_id, code),
    CHECK (expires_at > created_at)
);
CREATE INDEX receipt_revision_idx ON receipt (seller_id, revision);

-- deposit_type_id is informative; name and amount are the copy that counts. The app can only charge
-- types from its catalog and types are never deleted, so no foreign key is needed.
CREATE TABLE receipt_line (
    receipt_id      uuid        NOT NULL REFERENCES receipt ON DELETE CASCADE,
    position        int         NOT NULL,
    deposit_type_id uuid        NOT NULL,
    name            varchar(80) NOT NULL,
    amount_cents    bigint      NOT NULL CHECK (amount_cents > 0),
    quantity        int         NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (receipt_id, position)
);

CREATE TABLE refund (
    id          uuid        PRIMARY KEY,
    receipt_id  uuid        NOT NULL REFERENCES receipt ON DELETE CASCADE,
    refunded_at timestamptz NOT NULL
);
CREATE INDEX refund_receipt_idx ON refund (receipt_id);

CREATE TABLE refunded_item (
    refund_id uuid NOT NULL REFERENCES refund ON DELETE CASCADE,
    position  int  NOT NULL,
    quantity  int  NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (refund_id, position)
);
