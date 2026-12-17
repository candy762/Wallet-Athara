//! Background indexer. For every watched (address, network) it pulls new transfers from
//! the chain provider into Postgres, and resolves transactions that were broadcast
//! through this gateway but are still pending.

use std::time::Duration;

use tracing::{error, warn};

use crate::{
    cache::balances_key,
    models::NetworkId,
    providers::{ChainTxKind, Transfer, TxStatus},
    state::AppState,
};

pub async fn run(state: AppState, interval_secs: u64) {
    let mut tick = tokio::time::interval(Duration::from_secs(interval_secs.max(1)));
    loop {
        tick.tick().await;
        if let Err(e) = sync_once(&state).await {
            error!("indexer pass failed: {e:#}");
        }
    }
}

async fn sync_once(s: &AppState) -> anyhow::Result<()> {
    let watched: Vec<(String, String, Option<String>)> =
        sqlx::query_as("SELECT address, network, cursor FROM watched_addresses")
            .fetch_all(&s.db)
            .await?;

    for (address, network, cursor) in watched {
        let Ok(net) = network.parse::<NetworkId>() else {
            continue;
        };
        let (transfers, next) = match s
            .providers
            .chain
            .transfers_since(net, &address, cursor.as_deref())
            .await
        {
            Ok(v) => v,
            Err(e) => {
                warn!("transfers_since failed for {network}:{address}: {e}");
                continue;
            }
        };
        for t in &transfers {
            upsert_confirmed(s, net, &address, t).await?;
        }
        if !transfers.is_empty() {
            s.cache.del(&balances_key(net.as_str(), &address)).await;
        }
        if next != cursor {
            sqlx::query(
                "UPDATE watched_addresses SET cursor = $1 WHERE address = $2 AND network = $3",
            )
            .bind(next)
            .bind(&address)
            .bind(&network)
            .execute(&s.db)
            .await?;
        }
    }

    sqlx::query(
        "UPDATE transactions SET status = 'failed' \
         WHERE status = 'pending' AND created_at < now() - interval '15 minutes'",
    )
    .execute(&s.db)
    .await?;

    let pending: Vec<(String, String, String)> = sqlx::query_as(
        "SELECT tx_hash, address, network FROM transactions \
         WHERE status = 'pending' ORDER BY created_at LIMIT 100",
    )
    .fetch_all(&s.db)
    .await?;

    for (hash, address, network) in pending {
        let Ok(net) = network.parse::<NetworkId>() else {
            continue;
        };
        match s.providers.chain.tx_status(net, &hash).await {
            Ok(TxStatus::Pending) => {}
            Ok(status) => {
                sqlx::query(
                    "UPDATE transactions SET status = $1::text, \
                     confirmed_at = CASE WHEN $1::text = 'confirmed' THEN now() END \
                     WHERE tx_hash = $2 AND address = $3",
                )
                .bind(status.as_str())
                .bind(&hash)
                .bind(&address)
                .execute(&s.db)
                .await?;
                s.cache.del(&balances_key(net.as_str(), &address)).await;
            }
            Err(e) => warn!("tx_status failed for {hash}: {e}"),
        }
    }
    Ok(())
}

async fn upsert_confirmed(
    s: &AppState,
    net: NetworkId,
    address: &str,
    t: &Transfer,
) -> anyhow::Result<()> {
    let (kind, counterparty) = match t.kind {
        ChainTxKind::Swap => ("swapped", t.to.clone()),
        ChainTxKind::Transfer if net.kind().normalize(&t.to) == address => {
            ("received", t.from.clone())
        }
        ChainTxKind::Transfer => ("sent", t.to.clone()),
    };
    sqlx::query(
        "INSERT INTO transactions \
         (tx_hash, address, network, kind, status, token_id, to_token_id, counterparty, amount, amount_out, created_at, confirmed_at) \
         VALUES ($1, $2, $3, $4, 'confirmed', $5, $6, $7, $8, $9, $10, now()) \
         ON CONFLICT (tx_hash, address) DO UPDATE SET status = 'confirmed', confirmed_at = now()",
    )
    .bind(&t.tx_hash)
    .bind(address)
    .bind(net.as_str())
    .bind(kind)
    .bind(&t.token_id)
    .bind(&t.to_token_id)
    .bind(counterparty)
    .bind(t.amount)
    .bind(t.amount_out)
    .bind(t.timestamp)
    .execute(&s.db)
    .await?;
    Ok(())
}
