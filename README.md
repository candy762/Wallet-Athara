# Athara Wallet (frontend only)

Application ID: `wallet.athara.app`

Non-custodial wallet prototype in Jetpack Compose (Material 3, dark theme) with a Rust backend in `backend/`.
Balances, prices, fees, quotes and history come from the backend (`data/Api.kt`, `data/WalletStore.kt`).
`data/MockData.kt` only holds the placeholder wallet identity (addresses, seed phrase). No real key management or signing yet.

Run: `docker compose up --build`, then start the app on an emulator (it calls http://10.0.2.2:8080).
On a real device change `ApiConfig.BASE_URL` to your computer's LAN IP.

Screens: Welcome, Create wallet (phrase + verify), Import wallet, Wallet home
(balance, tokens, activity), Send, Receive (placeholder QR), Swap, Settings, Backup phrase.

Open the folder in Android Studio and let it sync (toolchain versions match your starter).


Assets: stablecoins only. USDC on Base, Arbitrum, Optimism, Solana; USDT on Arbitrum, Optimism, Solana
(USDT is not officially issued on Base). Swap supports same-network swaps and bridge-style cross-network swaps.
# Wallet-Athara
