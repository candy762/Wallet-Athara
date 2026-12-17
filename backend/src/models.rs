use std::str::FromStr;

use serde::{Deserialize, Serialize};

const BASE58: &str = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum AddressKind {
    Evm,
    Solana,
}

impl AddressKind {
    /// Shape check only. A production gateway should also verify EIP-55 checksums
    /// and decode base58 to confirm 32 bytes.
    pub fn is_valid(self, s: &str) -> bool {
        match self {
            AddressKind::Evm => {
                s.len() == 42
                    && s.starts_with("0x")
                    && s[2..].chars().all(|c| c.is_ascii_hexdigit())
            }
            AddressKind::Solana => {
                (32..=44).contains(&s.len()) && s.chars().all(|c| BASE58.contains(c))
            }
        }
    }

    /// EVM addresses are case-insensitive; Solana addresses are not.
    pub fn normalize(self, s: &str) -> String {
        match self {
            AddressKind::Evm => s.to_ascii_lowercase(),
            AddressKind::Solana => s.to_string(),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum NetworkId {
    Base,
    Arbitrum,
    Optimism,
    Solana,
}

impl NetworkId {
    pub const ALL: [NetworkId; 4] = [
        NetworkId::Base,
        NetworkId::Arbitrum,
        NetworkId::Optimism,
        NetworkId::Solana,
    ];

    pub fn as_str(self) -> &'static str {
        match self {
            NetworkId::Base => "base",
            NetworkId::Arbitrum => "arbitrum",
            NetworkId::Optimism => "optimism",
            NetworkId::Solana => "solana",
        }
    }

    pub fn display_name(self) -> &'static str {
        match self {
            NetworkId::Base => "Base",
            NetworkId::Arbitrum => "Arbitrum",
            NetworkId::Optimism => "Optimism",
            NetworkId::Solana => "Solana",
        }
    }

    pub fn kind(self) -> AddressKind {
        match self {
            NetworkId::Solana => AddressKind::Solana,
            _ => AddressKind::Evm,
        }
    }
}

impl FromStr for NetworkId {
    type Err = String;
    fn from_str(s: &str) -> Result<Self, Self::Err> {
        NetworkId::ALL
            .into_iter()
            .find(|n| n.as_str() == s)
            .ok_or_else(|| format!("unknown network '{s}'"))
    }
}

/// A stablecoin on a specific network. Only officially issued pairs are listed:
/// USDC on all four networks; USDT on Arbitrum, Optimism and Solana (not Base).
pub struct TokenSpec {
    pub symbol: &'static str,
    pub name: &'static str,
    pub network: NetworkId,
}

impl TokenSpec {
    /// e.g. "USDC-base". The Android app uses the same ids.
    pub fn id(&self) -> String {
        format!("{}-{}", self.symbol, self.network.as_str())
    }
}

pub static CATALOG: &[TokenSpec] = &[
    TokenSpec {
        symbol: "USDC",
        name: "USD Coin",
        network: NetworkId::Base,
    },
    TokenSpec {
        symbol: "USDC",
        name: "USD Coin",
        network: NetworkId::Arbitrum,
    },
    TokenSpec {
        symbol: "USDC",
        name: "USD Coin",
        network: NetworkId::Optimism,
    },
    TokenSpec {
        symbol: "USDC",
        name: "USD Coin",
        network: NetworkId::Solana,
    },
    TokenSpec {
        symbol: "USDT",
        name: "Tether",
        network: NetworkId::Arbitrum,
    },
    TokenSpec {
        symbol: "USDT",
        name: "Tether",
        network: NetworkId::Optimism,
    },
    TokenSpec {
        symbol: "USDT",
        name: "Tether",
        network: NetworkId::Solana,
    },
];

pub fn find_token(id: &str) -> Option<&'static TokenSpec> {
    CATALOG.iter().find(|t| t.id() == id)
}

pub fn valid_amount(a: f64) -> bool {
    a.is_finite() && a > 0.0 && a < 1e12
}
