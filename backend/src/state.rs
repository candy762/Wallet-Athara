use sqlx::PgPool;

use crate::{cache::Cache, providers::Providers};

#[derive(Clone)]
pub struct AppState {
    pub db: PgPool,
    pub cache: Cache,
    pub providers: Providers,
}
