package wallet.athara.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Live wallet state, loaded from the backend. UI reads these Compose-observable fields. */
object WalletStore {
    var tokens by mutableStateOf<List<Token>>(emptyList())
        private set
    var transactions by mutableStateOf<List<Tx>>(emptyList())
        private set
    var fees by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun feeUsd(network: Network): Double? = fees[network.id]

    /** Value-weighted 24h change across all holdings, in percent. */
    val dayChangePercent: Double
        get() {
            val total = tokens.sumOf { it.valueUsd }
            return if (total <= 0.0) 0.0 else tokens.sumOf { it.valueUsd * it.change24h } / total
        }

    suspend fun refresh() {
        try {
            coroutineScope {
                val p = async { AtharaApi.portfolio() }
                val h = async { AtharaApi.history() }
                val f = async { AtharaApi.fees() }
                tokens = p.await()
                transactions = h.await()
                fees = f.await()
            }
            error = null
        } catch (e: ApiException) {
            error = e.message
        } finally {
            loading = false
        }
    }
}
