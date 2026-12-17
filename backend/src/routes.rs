use std::collections::HashMap;

use axum::{
    extract::{DefaultBodyLimit, Path, Query, State},
    routing::{get, post},
    Json, Router,
};
use chrono::{DateTime, Duration, Utc};
use futures::future::try_join_all;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tower_http::{cors::CorsLayer, trace::TraceLayer};

use crate::{
    cache::balances_key,
    error::{AppError, AppResult},
    models::{find_token, valid_amount, AddressKind, NetworkId, CATALOG},
    providers::{PriceInfo, RawBalance, RouteQuote},
    state::AppState,
};

pub fn router(state: AppState) -> Router {
    Router::new()
        .route("/health", get(health))
        .route("/v1/networks", get(networks))
        .route("/v1/tokens", get(tokens))
        .route("/v1/fees", get(fees))
        .route("/v1/portfolio", get(portfolio))
        .route("/v1/history", get(history))
        .route("/v1/quote", post(quote))
        .route("/v1/transactions/broadcast", post(broadcast))
        .route("/v1/transactions/:network/:hash", get(tx_status))
        .layer(DefaultBodyLimit::max(64 * 1024))
        // Permissive CORS is for local development only. Lock this down before deploying.
        .layer(CorsLayer::permissive())
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

// ---------- helpers ----------

fn parse_network(s: &str) -> AppResult<NetworkId> {
    s.parse::<NetworkId>().map_err(AppError::BadRequest)
}

/// Validates and normalizes the optional `evm` / `solana` addresses of a request.
fn parse_addrs(evm: Option<&str>, solana: Option<&str>) -> AppResult<Vec<(AddressKind, String)>> {
    let mut out = Vec::new();
    for (kind, raw) in [(AddressKind::Evm, evm), (AddressKind::Solana, solana)] {
        if let Some(a) = raw.map(str::trim).filter(|a| !a.is_empty()) {
            if !kind.is_valid(a) {
                let label = if kind == AddressKind::Evm {
                    "EVM"
                } else {
                    "Solana"
                };
                return Err(AppError::BadRequest(format!("invalid {label} address")));
            }
            out.push((kind, kind.normalize(a)));
        }
    }
    if out.is_empty() {
        return Err(AppError::BadRequest(
            "provide at least one of: evm, solana".into(),
        ));
    }
    Ok(out)
}

async fn register_watched(s: &AppState, network: NetworkId, address: &str) -> AppResult<()> {
    sqlx::query(
        "INSERT INTO watched_addresses (address, network) VALUES ($1, $2) ON CONFLICT DO NOTHING",
    )
    .bind(address)
    .bind(network.as_str())
    .execute(&s.db)
    .await?;
    Ok(())
}

async fn get_prices(s: &AppState) -> AppResult<HashMap<String, PriceInfo>> {
    if let Some(p) = s.cache.get("prices").await {
        return Ok(p);
    }
    let p = s.providers.prices.prices().await?;
    s.cache.set("prices", &p, 30).await;
    Ok(p)
}

async fn balances_cached(
    s: &AppState,
    net: NetworkId,
    address: &str,
) -> AppResult<Vec<RawBalance>> {
    let key = balances_key(net.as_str(), address);
    if let Some(b) = s.cache.get(&key).await {
        return Ok(b);
    }
    let b = s.providers.chain.balances(net, address).await?;
    s.cache.set(&key, &b, 15).await;
    Ok(b)
}

// ---------- handlers ----------

async fn health(State(s): State<AppState>) -> AppResult<Json<Value>> {
    sqlx::query("SELECT 1").execute(&s.db).await?;
    Ok(Json(json!({ "status": "ok" })))
}

async fn networks() -> Json<Value> {
    let list: Vec<Value> = NetworkId::ALL
        .iter()
        .map(|n| {
            json!({
                "id": n.as_str(),
                "name": n.display_name(),
                "address_kind": if n.kind() == AddressKind::Evm { "evm" } else { "solana" },
            })
        })
        .collect();
    Json(json!(list))
}

async fn tokens() -> Json<Value> {
    let list: Vec<Value> = CATALOG
        .iter()
        .map(|t| json!({ "id": t.id(), "symbol": t.symbol, "name": t.name, "network": t.network.as_str() }))
        .collect();
    Json(json!(list))
}

#[derive(Serialize, Deserialize)]
struct FeeDto {
    network: String,
    fee_usd: f64,
}

async fn fees(State(s): State<AppState>) -> AppResult<Json<Vec<FeeDto>>> {
    if let Some(f) = s.cache.get::<Vec<FeeDto>>("fees").await {
        return Ok(Json(f));
    }
    let mut tasks = Vec::new();
    for net in NetworkId::ALL {
        let chain = s.providers.chain.clone();
        tasks.push(async move {
            chain.fee_usd(net).await.map(|fee| FeeDto {
                network: net.as_str().to_string(),
                fee_usd: fee,
            })
        });
    }
    let fees = try_join_all(tasks).await?;
    s.cache.set("fees", &fees, 20).await;
    Ok(Json(fees))
}

#[derive(Deserialize)]
struct PortfolioQuery {
    evm: Option<String>,
    solana: Option<String>,
}

#[derive(Serialize)]
struct TokenDto {
    id: String,
    symbol: &'static str,
    name: &'static str,
    network: &'static str,
    balance: f64,
    price_usd: f64,
    change_24h: f64,
    value_usd: f64,
}

#[derive(Serialize)]
struct PortfolioResponse {
    tokens: Vec<TokenDto>,
    total_usd: f64,
    updated_at: DateTime<Utc>,
}

async fn portfolio(
    State(s): State<AppState>,
    Query(q): Query<PortfolioQuery>,
) -> AppResult<Json<PortfolioResponse>> {
    let addrs = parse_addrs(q.evm.as_deref(), q.solana.as_deref())?;
    let prices = get_prices(&s).await?;

    let mut tasks = Vec::new();
    for net in NetworkId::ALL {
        if let Some((_, addr)) = addrs.iter().find(|(k, _)| *k == net.kind()) {
            register_watched(&s, net, addr).await?;
            let s = s.clone();
            let addr = addr.clone();
            tasks.push(async move { balances_cached(&s, net, &addr).await });
        }
    }
    let balances: Vec<RawBalance> = try_join_all(tasks).await?.into_iter().flatten().collect();

    let mut tokens = Vec::new();
    for spec in CATALOG {
        let id = spec.id();
        let Some(b) = balances.iter().find(|b| b.token_id == id) else {
            continue;
        };
        let p = prices.get(spec.symbol).copied().unwrap_or(PriceInfo {
            price_usd: 1.0,
            change_24h: 0.0,
        });
        tokens.push(TokenDto {
            id,
            symbol: spec.symbol,
            name: spec.name,
            network: spec.network.as_str(),
            balance: b.amount,
            price_usd: p.price_usd,
            change_24h: p.change_24h,
            value_usd: b.amount * p.price_usd,
        });
    }
    let total_usd = tokens.iter().map(|t| t.value_usd).sum();
    Ok(Json(PortfolioResponse {
        tokens,
        total_usd,
        updated_at: Utc::now(),
    }))
}

#[derive(Deserialize)]
struct HistoryQuery {
    evm: Option<String>,
    solana: Option<String>,
    limit: Option<i64>,
}

#[derive(sqlx::FromRow, Serialize)]
struct TxRow {
    tx_hash: String,
    address: String,
    network: String,
    kind: String,
    status: String,
    token_id: String,
    to_token_id: Option<String>,
    counterparty: String,
    amount: f64,
    amount_out: Option<f64>,
    created_at: DateTime<Utc>,
    confirmed_at: Option<DateTime<Utc>>,
}

async fn history(
    State(s): State<AppState>,
    Query(q): Query<HistoryQuery>,
) -> AppResult<Json<Value>> {
    let addrs = parse_addrs(q.evm.as_deref(), q.solana.as_deref())?;
    for net in NetworkId::ALL {
        if let Some((_, addr)) = addrs.iter().find(|(k, _)| *k == net.kind()) {
            register_watched(&s, net, addr).await?;
        }
    }
    let list: Vec<String> = addrs.into_iter().map(|(_, a)| a).collect();
    let limit = q.limit.unwrap_or(50).clamp(1, 200);
    let rows: Vec<TxRow> = sqlx::query_as(
        "SELECT tx_hash, address, network, kind, status, token_id, to_token_id, counterparty, \
                amount, amount_out, created_at, confirmed_at \
         FROM transactions WHERE address = ANY($1) ORDER BY created_at DESC LIMIT $2",
    )
    .bind(list)
    .bind(limit)
    .fetch_all(&s.db)
    .await?;
    Ok(Json(json!({ "transactions": rows })))
}

#[derive(Deserialize)]
struct QuoteReq {
    from_token_id: String,
    to_token_id: String,
    amount: f64,
}

#[derive(Serialize)]
struct QuoteResp {
    quote_id: String,
    from_token_id: String,
    to_token_id: String,
    amount_in: f64,
    #[serde(flatten)]
    route: RouteQuote,
    expires_at: DateTime<Utc>,
}

async fn quote(State(s): State<AppState>, Json(req): Json<QuoteReq>) -> AppResult<Json<QuoteResp>> {
    let from = find_token(&req.from_token_id)
        .ok_or_else(|| AppError::BadRequest("unknown from_token_id".into()))?;
    let to = find_token(&req.to_token_id)
        .ok_or_else(|| AppError::BadRequest("unknown to_token_id".into()))?;
    if from.id() == to.id() {
        return Err(AppError::BadRequest(
            "from and to tokens must differ".into(),
        ));
    }
    if !valid_amount(req.amount) {
        return Err(AppError::BadRequest("invalid amount".into()));
    }
    let route = s.providers.quotes.quote(from, to, req.amount).await?;
    Ok(Json(QuoteResp {
        quote_id: uuid::Uuid::new_v4().to_string(),
        from_token_id: from.id(),
        to_token_id: to.id(),
        amount_in: req.amount,
        route,
        expires_at: Utc::now() + Duration::seconds(30),
    }))
}

#[derive(Deserialize)]
struct BroadcastReq {
    network: String,
    signed_tx: String,
    meta: TxMeta,
}

/// What the wallet says the transaction is, used to index it as pending.
/// The chain is the source of truth; the indexer reconciles with it.
#[derive(Deserialize)]
struct TxMeta {
    kind: String, // "send" | "swap"
    from_address: String,
    /// send: recipient. swap: the wallet's own address on the destination network.
    to_address: Option<String>,
    token_id: String,
    to_token_id: Option<String>,
    amount: f64,
    amount_out: Option<f64>,
}

async fn broadcast(
    State(s): State<AppState>,
    Json(req): Json<BroadcastReq>,
) -> AppResult<Json<Value>> {
    let net = parse_network(&req.network)?;
    let m = &req.meta;
    if req.signed_tx.trim().is_empty() || req.signed_tx.len() > 16_384 {
        return Err(AppError::BadRequest(
            "signed_tx is empty or too large".into(),
        ));
    }
    let spec = find_token(&m.token_id)
        .filter(|t| t.network == net)
        .ok_or_else(|| AppError::BadRequest("token is not available on this network".into()))?;
    if !valid_amount(m.amount) {
        return Err(AppError::BadRequest("invalid amount".into()));
    }
    let kind = net.kind();
    if !kind.is_valid(&m.from_address) {
        return Err(AppError::BadRequest("invalid from_address".into()));
    }
    let from = kind.normalize(&m.from_address);

    let (row_kind, counterparty, to_token_id, dest) = match m.kind.as_str() {
        "send" => {
            let to = m
                .to_address
                .as_deref()
                .filter(|a| kind.is_valid(a))
                .map(|a| kind.normalize(a))
                .ok_or_else(|| AppError::BadRequest("invalid to_address".into()))?;
            ("sent", to, None, None)
        }
        "swap" => {
            let to_spec = m
                .to_token_id
                .as_deref()
                .and_then(find_token)
                .filter(|t| t.id() != spec.id())
                .ok_or_else(|| AppError::BadRequest("invalid to_token_id".into()))?;
            let dk = to_spec.network.kind();
            let to = m
                .to_address
                .as_deref()
                .filter(|a| dk.is_valid(a))
                .map(|a| dk.normalize(a))
                .ok_or_else(|| {
                    AppError::BadRequest("invalid to_address for destination network".into())
                })?;
            (
                "swapped",
                to.clone(),
                Some(to_spec.id()),
                Some((to_spec.network, to)),
            )
        }
        _ => return Err(AppError::BadRequest("kind must be 'send' or 'swap'".into())),
    };

    let tx_hash = s.providers.chain.broadcast(net, &req.signed_tx).await?;

    sqlx::query(
        "INSERT INTO transactions \
         (tx_hash, address, network, kind, status, token_id, to_token_id, counterparty, amount, amount_out) \
         VALUES ($1, $2, $3, $4, 'pending', $5, $6, $7, $8, $9) ON CONFLICT DO NOTHING",
    )
    .bind(&tx_hash)
    .bind(&from)
    .bind(net.as_str())
    .bind(row_kind)
    .bind(spec.id())
    .bind(to_token_id)
    .bind(counterparty)
    .bind(m.amount)
    .bind(m.amount_out)
    .execute(&s.db)
    .await?;

    register_watched(&s, net, &from).await?;
    s.cache.del(&balances_key(net.as_str(), &from)).await;
    if let Some((dest_net, dest_addr)) = dest {
        s.cache
            .del(&balances_key(dest_net.as_str(), &dest_addr))
            .await;
    }
    Ok(Json(json!({ "tx_hash": tx_hash, "status": "pending" })))
}

async fn tx_status(
    State(s): State<AppState>,
    Path((network, hash)): Path<(String, String)>,
) -> AppResult<Json<Value>> {
    let net = parse_network(&network)?;
    if hash.is_empty() || hash.len() > 128 {
        return Err(AppError::BadRequest("invalid transaction hash".into()));
    }
    let status = s.providers.chain.tx_status(net, &hash).await?;
    Ok(Json(
        json!({ "tx_hash": hash, "network": net.as_str(), "status": status.as_str() }),
    ))
}
