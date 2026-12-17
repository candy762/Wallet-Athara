//! In-memory fake chain, prices and quotes. Deterministic starting balances,
//! a ledger that really moves money between addresses, and a 5s confirmation delay.
//!
//! The "signed transaction" the mock accepts is a JSON document (see `MockTx`).
//! A real provider would accept a chain-specific signed byte string instead.

use std::{
    collections::{hash_map::DefaultHasher, HashMap, HashSet},
    fmt::Write as _,
    hash::{Hash, Hasher},
    sync::{Arc, Mutex, MutexGuard},
    time::{Duration, Instant},
};

use async_trait::async_trait;
use chrono::{Duration as ChronoDuration, Utc};
use serde::Deserialize;

use super::*;
use crate::models::{find_token, valid_amount, AddressKind, NetworkId, CATALOG};

const CONFIRM_DELAY: Duration = Duration::from_secs(5);
const BASE58: &[u8] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const CP_EVM: &str = "0x9a3f5c1d8e2b47a6f0c3d9b8e1a2c4d5e6f7c21b";
const CP_SOL: &str = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM";

pub fn providers() -> Providers {
    Providers {
        chain: Arc::new(MockChain::default()),
        prices: Arc::new(MockPrices),
        quotes: Arc::new(MockQuotes),
    }
}

pub fn mock_fee_usd(network: NetworkId) -> f64 {
    match network {
        NetworkId::Base | NetworkId::Optimism => 0.01,
        NetworkId::Arbitrum => 0.02,
        NetworkId::Solana => 0.001,
    }
}

/// What the Android app sends as `signed_tx` while it has no real signer.
#[derive(Deserialize)]
struct MockTx {
    kind: String, // "send" | "swap"
    from: String,
    to: Option<String>, // recipient (send) or own receiving address on the destination network (swap)
    token_id: String,
    to_token_id: Option<String>,
    amount: f64,
    amount_out: Option<f64>,
}

struct StoredTransfer {
    seq: u64,
    visible_at: Instant,
    transfer: Transfer,
}

#[derive(Default)]
struct Ledger {
    balances: HashMap<(String, String), f64>,
    transfers: Vec<StoredTransfer>,
    seeded: HashSet<String>,
    seq: u64,
}

fn base_balance(addr: &str, token_id: &str) -> f64 {
    let mut h = DefaultHasher::new();
    addr.hash(&mut h);
    token_id.hash(&mut h);
    50.0 + (h.finish() % 90_000) as f64 / 100.0
}

fn fake_hash(kind: AddressKind) -> String {
    let bytes: Vec<u8> = (0..4)
        .flat_map(|_| *uuid::Uuid::new_v4().as_bytes())
        .collect();
    match kind {
        AddressKind::Evm => {
            let mut hex = String::from("0x");
            for b in &bytes[..32] {
                let _ = write!(hex, "{b:02x}");
            }
            hex
        }
        AddressKind::Solana => bytes
            .iter()
            .map(|b| BASE58[*b as usize % BASE58.len()] as char)
            .collect(),
    }
}

fn round2(x: f64) -> f64 {
    (x * 100.0).round() / 100.0
}

impl Ledger {
    fn balance(&mut self, addr: &str, token_id: &str) -> &mut f64 {
        self.balances
            .entry((addr.to_string(), token_id.to_string()))
            .or_insert_with(|| base_balance(addr, token_id))
    }

    fn push(&mut self, transfer: Transfer, delay: Duration) {
        self.seq += 1;
        self.transfers.push(StoredTransfer {
            seq: self.seq,
            visible_at: Instant::now() + delay,
            transfer,
        });
    }

    /// Gives a brand-new address a little history so the app has something to show.
    fn ensure_seeded(&mut self, addr: &str, kind: AddressKind) {
        if !self.seeded.insert(addr.to_string()) {
            return;
        }
        let now = Utc::now();
        let seed =
            |network: NetworkId, token_id: &str, from: &str, to: &str, amount: f64, days: i64| {
                Transfer {
                    tx_hash: fake_hash(network.kind()),
                    network,
                    kind: ChainTxKind::Transfer,
                    token_id: token_id.to_string(),
                    to_token_id: None,
                    from: from.to_string(),
                    to: to.to_string(),
                    amount,
                    amount_out: None,
                    timestamp: now - ChronoDuration::days(days),
                }
            };
        let items = match kind {
            AddressKind::Evm => vec![
                seed(NetworkId::Base, "USDC-base", CP_EVM, addr, 120.0, 5),
                seed(NetworkId::Arbitrum, "USDT-arbitrum", addr, CP_EVM, 40.0, 3),
            ],
            AddressKind::Solana => vec![seed(
                NetworkId::Solana,
                "USDC-solana",
                CP_SOL,
                addr,
                200.0,
                2,
            )],
        };
        for t in items {
            self.push(t, Duration::ZERO);
        }
    }
}

#[derive(Default)]
pub struct MockChain {
    ledger: Mutex<Ledger>,
}

impl MockChain {
    fn ledger(&self) -> MutexGuard<'_, Ledger> {
        self.ledger.lock().unwrap_or_else(|e| e.into_inner())
    }
}

#[async_trait]
impl ChainProvider for MockChain {
    async fn balances(
        &self,
        network: NetworkId,
        address: &str,
    ) -> Result<Vec<RawBalance>, ProviderError> {
        let mut l = self.ledger();
        l.ensure_seeded(address, network.kind());
        Ok(CATALOG
            .iter()
            .filter(|t| t.network == network)
            .map(|t| {
                let id = t.id();
                let amount = round2(*l.balance(address, &id));
                RawBalance {
                    token_id: id,
                    amount,
                }
            })
            .collect())
    }

    async fn transfers_since(
        &self,
        network: NetworkId,
        address: &str,
        cursor: Option<&str>,
    ) -> Result<(Vec<Transfer>, Option<String>), ProviderError> {
        let after: u64 = cursor.and_then(|c| c.parse().ok()).unwrap_or(0);
        let kind = network.kind();
        let mut l = self.ledger();
        l.ensure_seeded(address, kind);
        let now = Instant::now();
        let mut out = Vec::new();
        let mut max = after;
        for s in &l.transfers {
            if s.seq <= after {
                continue;
            }
            // Entries are in seq order; stop at the first one still "unconfirmed"
            // so the cursor never skips past it.
            if s.visible_at > now {
                break;
            }
            max = max.max(s.seq);
            let t = &s.transfer;
            if t.network == network
                && (kind.normalize(&t.from) == address || kind.normalize(&t.to) == address)
            {
                out.push(t.clone());
            }
        }
        Ok((out, Some(max.to_string())))
    }

    async fn fee_usd(&self, network: NetworkId) -> Result<f64, ProviderError> {
        Ok(mock_fee_usd(network))
    }

    async fn broadcast(
        &self,
        network: NetworkId,
        signed_tx: &str,
    ) -> Result<String, ProviderError> {
        let tx: MockTx = serde_json::from_str(signed_tx).map_err(|_| {
            ProviderError::Rejected("signed_tx is not a valid mock transaction".into())
        })?;
        let kind = network.kind();
        let spec = find_token(&tx.token_id)
            .filter(|t| t.network == network)
            .ok_or_else(|| {
                ProviderError::Rejected("token is not available on this network".into())
            })?;
        if !valid_amount(tx.amount) {
            return Err(ProviderError::Rejected("invalid amount".into()));
        }
        let from = kind.normalize(&tx.from);
        let token_id = spec.id();
        let hash = fake_hash(kind);

        let mut l = self.ledger();
        l.ensure_seeded(&from, kind);
        let have = *l.balance(&from, &token_id);
        if have + 1e-9 < tx.amount {
            return Err(ProviderError::Rejected(format!(
                "insufficient balance: you have {have:.2} {}",
                spec.symbol
            )));
        }

        match tx.kind.as_str() {
            "send" => {
                let to = tx
                    .to
                    .as_deref()
                    .filter(|a| kind.is_valid(a))
                    .map(|a| kind.normalize(a))
                    .ok_or_else(|| {
                        ProviderError::Rejected("missing or invalid recipient".into())
                    })?;
                *l.balance(&from, &token_id) -= tx.amount;
                *l.balance(&to, &token_id) += tx.amount;
                l.push(
                    Transfer {
                        tx_hash: hash.clone(),
                        network,
                        kind: ChainTxKind::Transfer,
                        token_id,
                        to_token_id: None,
                        from,
                        to,
                        amount: tx.amount,
                        amount_out: None,
                        timestamp: Utc::now(),
                    },
                    CONFIRM_DELAY,
                );
            }
            "swap" => {
                let to_spec = tx
                    .to_token_id
                    .as_deref()
                    .and_then(find_token)
                    .ok_or_else(|| ProviderError::Rejected("unknown destination token".into()))?;
                let to_kind = to_spec.network.kind();
                let to_addr = tx
                    .to
                    .as_deref()
                    .filter(|a| to_kind.is_valid(a))
                    .map(|a| to_kind.normalize(a))
                    .ok_or_else(|| {
                        ProviderError::Rejected(
                            "missing receiving address for destination network".into(),
                        )
                    })?;
                // A real swap/bridge computes the output on-chain; the mock trusts the quote.
                let out = tx
                    .amount_out
                    .filter(|o| valid_amount(*o))
                    .unwrap_or(tx.amount * 0.998);
                *l.balance(&from, &token_id) -= tx.amount;
                *l.balance(&to_addr, &to_spec.id()) += out;
                l.push(
                    Transfer {
                        tx_hash: hash.clone(),
                        network,
                        kind: ChainTxKind::Swap,
                        token_id,
                        to_token_id: Some(to_spec.id()),
                        from,
                        to: to_addr,
                        amount: tx.amount,
                        amount_out: Some(out),
                        timestamp: Utc::now(),
                    },
                    CONFIRM_DELAY,
                );
            }
            other => {
                return Err(ProviderError::Rejected(format!(
                    "unknown transaction kind '{other}'"
                )))
            }
        }
        Ok(hash)
    }

    async fn tx_status(
        &self,
        _network: NetworkId,
        tx_hash: &str,
    ) -> Result<TxStatus, ProviderError> {
        let l = self.ledger();
        match l.transfers.iter().find(|s| s.transfer.tx_hash == tx_hash) {
            Some(s) if s.visible_at <= Instant::now() => Ok(TxStatus::Confirmed),
            Some(_) => Ok(TxStatus::Pending),
            None => Err(ProviderError::Rejected("unknown transaction".into())),
        }
    }
}

pub struct MockPrices;

#[async_trait]
impl PriceProvider for MockPrices {
    async fn prices(&self) -> Result<HashMap<String, PriceInfo>, ProviderError> {
        let t = Utc::now().timestamp() as f64 / 300.0;
        let r4 = |x: f64| (x * 10_000.0).round() / 10_000.0;
        let r2 = |x: f64| (x * 100.0).round() / 100.0;
        Ok(HashMap::from([
            (
                "USDC".to_string(),
                PriceInfo {
                    price_usd: r4(1.0 + 0.0004 * t.sin()),
                    change_24h: r2(0.01 * (t / 7.0).sin()),
                },
            ),
            (
                "USDT".to_string(),
                PriceInfo {
                    price_usd: r4(1.0 + 0.0006 * (t + 2.0).sin()),
                    change_24h: r2(0.02 * (t / 5.0).cos()),
                },
            ),
        ]))
    }
}

pub struct MockQuotes;

#[async_trait]
impl QuoteProvider for MockQuotes {
    async fn quote(
        &self,
        from: &TokenSpec,
        to: &TokenSpec,
        amount: f64,
    ) -> Result<RouteQuote, ProviderError> {
        let bridge = from.network != to.network;
        let fee_percent = if bridge { 0.2 } else { 0.1 };
        let bridge_fee_usd = if bridge { 0.30 } else { 0.0 };
        let rate = 1.0; // stablecoin to stablecoin
        let estimated_out = (amount * rate * (1.0 - fee_percent / 100.0) - bridge_fee_usd).max(0.0);
        Ok(RouteQuote {
            bridge,
            rate,
            fee_percent,
            bridge_fee_usd,
            network_fee_usd: mock_fee_usd(from.network),
            slippage_percent: 0.5,
            estimated_out,
            eta_seconds: if bridge { 120 } else { 10 },
        })
    }
}
