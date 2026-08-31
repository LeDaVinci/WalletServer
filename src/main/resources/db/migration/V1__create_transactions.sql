CREATE TABLE transactions (
    id UUID PRIMARY KEY,
    chain_id BIGINT NOT NULL,
    transaction_hash VARCHAR(66) NOT NULL,
    from_address VARCHAR(42) NOT NULL,
    to_address VARCHAR(42) NOT NULL,
    value_wei NUMERIC(78, 0) NOT NULL,
    nonce NUMERIC(78, 0) NOT NULL,
    status VARCHAR(16) NOT NULL,
    block_number NUMERIC(78, 0),
    gas_used NUMERIC(78, 0),
    effective_gas_price NUMERIC(78, 0),
    submitted_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT transactions_chain_hash_unique UNIQUE (chain_id, transaction_hash),
    CONSTRAINT transactions_hash_format CHECK (transaction_hash ~ '^0x[0-9a-f]{64}$'),
    CONSTRAINT transactions_from_address_format CHECK (from_address ~ '^0x[0-9a-f]{40}$'),
    CONSTRAINT transactions_to_address_format CHECK (to_address ~ '^0x[0-9a-f]{40}$'),
    CONSTRAINT transactions_value_non_negative CHECK (value_wei >= 0),
    CONSTRAINT transactions_nonce_non_negative CHECK (nonce >= 0),
    CONSTRAINT transactions_status_allowed CHECK (status IN ('PENDING', 'CONFIRMED', 'FAILED'))
);

CREATE INDEX transactions_from_address_submitted_at_idx
    ON transactions (from_address, submitted_at DESC);

CREATE INDEX transactions_to_address_submitted_at_idx
    ON transactions (to_address, submitted_at DESC);

CREATE INDEX transactions_pending_updated_at_idx
    ON transactions (updated_at)
    WHERE status = 'PENDING';
