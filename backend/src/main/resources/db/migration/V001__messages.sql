CREATE TABLE accounts (
    id text PRIMARY KEY,
    display_name text NOT NULL,
    password_hash text NOT NULL
);
CREATE TABLE sessions (
    token_hash text PRIMARY KEY,
    account_id text NOT NULL REFERENCES accounts,
    expires_at timestamptz NOT NULL
);
CREATE INDEX sessions_expiry ON sessions(expires_at);
CREATE TABLE conversations (
    id uuid PRIMARY KEY,
    last_seq bigint NOT NULL DEFAULT 0 CHECK (last_seq >= 0)
);
CREATE TABLE participants (
    conversation_id uuid REFERENCES conversations,
    account_id text REFERENCES accounts,
    PRIMARY KEY (conversation_id, account_id)
);
CREATE TABLE messages (
    id uuid PRIMARY KEY,
    conversation_id uuid NOT NULL,
    sender_id text NOT NULL,
    client_id uuid NOT NULL,
    seq bigint NOT NULL CHECK (seq > 0),
    body text NOT NULL CHECK (octet_length(body) BETWEEN 1 AND 16384),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (conversation_id, sender_id) REFERENCES participants,
    UNIQUE (sender_id, client_id),
    UNIQUE (conversation_id, seq)
);
CREATE TABLE outbox (
    message_id uuid PRIMARY KEY REFERENCES messages,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    available_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    lease_id uuid,
    attempts integer NOT NULL DEFAULT 0,
    sent_at timestamptz,
    quarantined boolean NOT NULL DEFAULT false
);
CREATE INDEX pending_delivery ON outbox(available_at) WHERE sent_at IS NULL AND NOT quarantined;
