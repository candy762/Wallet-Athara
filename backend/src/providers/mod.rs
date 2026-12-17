//! Provider traits. The gateway only talks to these; swap `mock` for real
//! implementations (Alchemy / Helius RPC, CoinGecko prices, Jupiter / LI.FI quotes)
//! by adding a module here and registering it in `build`.

pub mod mock;

use std::{collections::HashMap, sync::Arc};

use async_trait::async_trait;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};

use crate::{
    config::Config,
    models::{NetworkId, TokenSpec},
};

#[derive(Debug, thiserror::Error)]
pub enum ProviderError {
    /// The provider understood the request and refused it (bad tx, no funds...).
    #[error("{0}")]
    Rejected(String),
    /// The provider could not be reached or failed.
    #[error("{0}")]
    #[allow(dead_code)] // returned by real network-backed providers; the mock never fails
    Unavailable(String),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RawBalance {
    pub token_id: String,
    pub amount: f64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ChainTxKind {
    Transfer,
    Swap,
}

/// A confirmed on-chain movement as reported by a provider.
#[derive(Debug, Clone)]
pub struct Transfer {
    pub tx_hash: String,
    pub network: NetworkId,
    pub kind: ChainTxKind,
    pub token_id: String,
    pub to_token_id: Option<String>,
    pub from: String,
    pub to: String,
    pub amount: f64,
    pub amount_out: Option<f64>,
    pub timestamp: DateTime<Utc>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TxStatus {
    Pending,
    Confirmed,
    #[allow(dead_code)] // reported by real chains for reverted transactions
    Failed,
}

impl TxStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            TxStatus::Pending => "pending",
            TxStatus::Confirmed => "confirmed",
            TxStatus::Failed => "failed",
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
pub struct PriceInfo {
    pub price_usd: f64,
    pub change_24h: f64,
}

#[derive(Debug, Clone, Serialize)]
pub struct RouteQuote {
    pub bridge: bool,
    pub rate: f64,
    pub fee_percent: f64,
    pub bridge_fee_usd: f64,
    pub network_fee_usd: f64,
    pub slippage_percent: f64,
    pub estimated_out: f64,
    pub eta_seconds: u32,
}

#[async_trait]
pub trait ChainProvider: Send + Sync {
    /// Balances of every catalog token on `network` for `address`.
    async fn balances(
        &self,
        network: NetworkId,
        address: &str,
    ) -> Result<Vec<RawBalance>, ProviderError>;
    /// Confirmed transfers touching `address` after `cursor`, plus the next cursor.
    async fn transfers_since(
        &self,
        network: NetworkId,
        address: &str,
        cursor: Option<&str>,
    ) -> Result<(Vec<Transfer>, Option<String>), ProviderError>;
    async fn fee_usd(&self, network: NetworkId) -> Result<f64, ProviderError>;
    /// Relay an already-signed transaction. The gateway never sees private keys.
    async fn broadcast(&self, network: NetworkId, signed_tx: &str)
        -> Result<String, ProviderError>;
    async fn tx_status(&self, network: NetworkId, tx_hash: &str)
        -> Result<TxStatus, ProviderError>;
}

#[async_trait]
pub trait PriceProvider: Send + Sync {
    /// Prices keyed by token symbol.
    async fn prices(&self) -> Result<HashMap<String, PriceInfo>, ProviderError>;
}

#[async_trait]
pub trait QuoteProvider: Send + Sync {
    async fn quote(
        &self,
        from: &TokenSpec,
        to: &TokenSpec,
        amount: f64,
    ) -> Result<RouteQuote, ProviderError>;
}

#[derive(Clone)]
pub struct Providers {
    pub chain: Arc<dyn ChainProvider>,
    pub prices: Arc<dyn PriceProvider>,
    pub quotes: Arc<dyn QuoteProvider>,
}

pub fn build(config: &Config) -> anyhow::Result<Providers> {
    match config.provider.as_str() {
        "mock" => Ok(mock::providers()),
        other => anyhow::bail!(
            "unknown PROVIDER '{other}'. Implement the traits in providers/ and register it in providers::build"
        ),
    }
}
