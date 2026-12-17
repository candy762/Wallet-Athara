# Athara backend (Rust)

Non-custodial gateway for the Athara wallet. **It never sees private keys**: the app signs
locally and the server only relays signed transactions and serves read-only data.

```
Android app ──HTTP──> Axum gateway ──> providers (mock now; Alchemy/Helius/CoinGecko/Jupiter/LI.FI later)
                         │  ├── Redis    balance / price / fee cache (optional: gateway runs without it)
                         │  └── Postgres watched addresses + transaction history
                         └── indexer task: pulls transfers per watched address, resolves pending txs
```

## Run

```bash
docker compose up --build        # from the project root: postgres + redis + backend on :8080
curl localhost:8080/health
```

Or locally: start Postgres and Redis, copy `.env.example` to `.env`, export it, `cargo run`.
Migrations in `migrations/` run automatically on startup.

## API

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/health` | Liveness and DB check |
| GET | `/v1/networks`, `/v1/tokens` | Supported networks and token catalog |
| GET | `/v1/fees` | Network fee estimate in USD per network (cached 20s) |
| GET | `/v1/portfolio?evm=0x…&solana=…` | Balances, prices, total (balances cached 15s, prices 30s). Also registers the addresses for indexing |
| GET | `/v1/history?evm=…&solana=…&limit=50` | Indexed transaction history from Postgres |
| POST | `/v1/quote` | `{from_token_id, to_token_id, amount}` → swap or bridge quote |
| POST | `/v1/transactions/broadcast` | `{network, signed_tx, meta}` → relays the signed tx, stores it as pending |
| GET | `/v1/transactions/:network/:hash` | Status: pending, confirmed, failed |

Token ids look like `USDC-base`, `USDT-solana`. USDT is not offered on Base (not officially issued there).

## Swapping in real providers

Implement `ChainProvider`, `PriceProvider` and `QuoteProvider` from `src/providers/mod.rs`
(for example `providers/alchemy.rs`), add a match arm in `providers::build`, and run with
`PROVIDER=<name>`. Routes, cache, indexer and database do not change.

## What the mock does

- Deterministic starting balances per address, and a ledger that really moves money on send/swap.
- New addresses get a little seeded history. Transactions confirm 5 seconds after broadcast.
- `signed_tx` is a JSON document (see `MockTx` in `providers/mock.rs`); the app's `DemoSigner` produces it.

## Before production

- Amounts are `f64` and `DOUBLE PRECISION` for simplicity. Use integer base units or decimals for real money.
- Address validation checks shape only; add EIP-55 checksum and base58 length decoding.
- Add rate limiting, authentication or API keys, HTTPS, and restrict CORS (currently permissive).
- Quotes are not stored or enforced at broadcast time; real aggregators return executable routes.
- RPC providers can see the IPs and addresses you query, so consider letting users pick their own endpoint.
