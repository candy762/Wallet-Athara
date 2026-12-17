package wallet.athara.app.data

import androidx.compose.ui.graphics.Color

enum class AddressKind { Evm, Solana }

data class Network(
    /** Matches the backend's network id: base, arbitrum, optimism, solana. */
    val id: String,
    val name: String,
    val kind: AddressKind,
    val address: String,
    val color: Color,
) {
    /** Basic shape check only; a real wallet must validate checksums / base58 decoding. */
    fun isValidAddress(input: String): Boolean = when (kind) {
        AddressKind.Evm -> input.startsWith("0x") && input.length == 42
        AddressKind.Solana -> input.length in 32..44 && input.all { it in BASE58 }
    }

    val addressHint: String get() = if (kind == AddressKind.Evm) "0x…" else "Solana address"

    private companion object {
        const val BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    }
}

data class Token(
    /** Backend token id, e.g. "USDC-base". */
    val id: String,
    val symbol: String,
    val name: String,
    val network: Network,
    val balance: Double,
    val priceUsd: Double,
    val change24h: Double,
    val color: Color,
) {
    val valueUsd: Double get() = balance * priceUsd
}

enum class TxType { Sent, Received, Swapped }

data class Tx(
    val type: TxType,
    val title: String,
    val subtitle: String,
    val amount: String,
    val time: String,
)

/**
 * Placeholder wallet identity (name, addresses, seed phrase, network list).
 * Balances, prices, fees and history now come from the backend via [AtharaApi] / [WalletStore].
 */
object MockData {
    const val walletName = "Main Wallet"

    // Placeholder addresses. A real wallet derives these from the seed (BIP-44;
    // Solana uses ed25519 / SLIP-10). One EVM address is shared by Base, Arbitrum, Optimism.
    private const val evmAddress = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F"
    private const val solanaAddress = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"

    val base = Network("base", "Base", AddressKind.Evm, evmAddress, Color(0xFF0052FF))
    val arbitrum = Network("arbitrum", "Arbitrum", AddressKind.Evm, evmAddress, Color(0xFF28A0F0))
    val optimism = Network("optimism", "Optimism", AddressKind.Evm, evmAddress, Color(0xFFFF0420))
    val solana = Network("solana", "Solana", AddressKind.Solana, solanaAddress, Color(0xFF9945FF))

    val networks = listOf(base, arbitrum, optimism, solana)

    // Placeholder words for the UI. A real wallet must generate a BIP-39 phrase
    // from secure entropy inside the keystore layer.
    val mnemonic = listOf(
        "ocean", "lantern", "vivid", "marble", "swift", "garden",
        "pilot", "copper", "feather", "tunnel", "bright", "anchor",
    )
}
