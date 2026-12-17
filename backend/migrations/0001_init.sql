-- Addresses the indexer follows. EVM addresses are stored lowercase.
CREATE TABLE watched_addresses (
    address   TEXT NOT NULL,
    network   TEXT NOT NULL,
    cursor    TEXT,
    added_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (address, network)
);

-- One row per (transaction, wallet address) so both sides of a transfer can be indexed.
CREATE TABLE transactions (
    tx_hash       TEXT NOT NULL,
    address       TEXT NOT NULL,
    network       TEXT NOT NULL,
    kind          TEXT NOT NULL CHECK (kind IN ('sent', 'received', 'swapped')),
    status        TEXT NOT NULL CHECK (status IN ('pending', 'confirmed', 'failed')),
    token_id      TEXT NOT NULL,
    to_token_id   TEXT,
    counterparty  TEXT NOT NULL,
    amount        DOUBLE PRECISION NOT NULL,
    amount_out    DOUBLE PRECISION,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at  TIMESTAMPTZ,
    PRIMARY KEY (tx_hash, address)
);

CREATE INDEX transactions_address_created_idx ON transactions (address, created_at DESC);
CREATE INDEX transactions_pending_idx ON transactions (created_at) WHERE status = 'pending';
