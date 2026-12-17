use redis::{aio::ConnectionManager, AsyncCommands};
use serde::{de::DeserializeOwned, Serialize};
use tracing::warn;

/// Redis-backed JSON cache. If Redis is down the gateway keeps working and simply
/// goes to the providers every time.
#[derive(Clone)]
pub struct Cache {
    conn: Option<ConnectionManager>,
}

impl Cache {
    pub async fn connect(url: &str) -> Self {
        let conn = match redis::Client::open(url) {
            Ok(client) => match ConnectionManager::new(client).await {
                Ok(c) => Some(c),
                Err(e) => {
                    warn!("redis unavailable, running without cache: {e}");
                    None
                }
            },
            Err(e) => {
                warn!("invalid REDIS_URL, running without cache: {e}");
                None
            }
        };
        Self { conn }
    }

    pub async fn get<T: DeserializeOwned>(&self, key: &str) -> Option<T> {
        let mut conn = self.conn.clone()?;
        let raw: Option<String> = match conn.get(key).await {
            Ok(v) => v,
            Err(e) => {
                warn!("cache get failed: {e}");
                return None;
            }
        };
        serde_json::from_str(&raw?).ok()
    }

    pub async fn set<T: Serialize>(&self, key: &str, value: &T, ttl_secs: u64) {
        let Some(mut conn) = self.conn.clone() else {
            return;
        };
        let Ok(json) = serde_json::to_string(value) else {
            return;
        };
        let res: redis::RedisResult<()> = conn.set_ex(key, json, ttl_secs).await;
        if let Err(e) = res {
            warn!("cache set failed: {e}");
        }
    }

    pub async fn del(&self, key: &str) {
        let Some(mut conn) = self.conn.clone() else {
            return;
        };
        let res: redis::RedisResult<()> = conn.del(key).await;
        if let Err(e) = res {
            warn!("cache del failed: {e}");
        }
    }
}

pub fn balances_key(network: &str, address: &str) -> String {
    format!("bal:{network}:{address}")
}
