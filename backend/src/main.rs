mod cache;
mod config;
mod error;
mod indexer;
mod models;
mod providers;
mod routes;
mod state;

use sqlx::postgres::PgPoolOptions;
use tracing::info;
use tracing_subscriber::EnvFilter;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info")),
        )
        .init();

    let config = config::Config::from_env()?;

    let db = PgPoolOptions::new()
        .max_connections(10)
        .connect(&config.database_url)
        .await?;
    sqlx::migrate!("./migrations").run(&db).await?;

    let state = state::AppState {
        db,
        cache: cache::Cache::connect(&config.redis_url).await,
        providers: providers::build(&config)?,
    };

    tokio::spawn(indexer::run(state.clone(), config.indexer_interval_secs));

    let listener = tokio::net::TcpListener::bind(&config.bind_addr).await?;
    info!(
        "athara-backend listening on {} (provider: {})",
        config.bind_addr, config.provider
    );
    axum::serve(listener, routes::router(state))
        .with_graceful_shutdown(async {
            let _ = tokio::signal::ctrl_c().await;
        })
        .await?;
    Ok(())
}
