package wallet.athara.app.data

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

object ApiConfig {
    /**
     * 10.0.2.2 is the host machine as seen from the Android emulator.
     * On a real device use your computer's LAN IP, and switch to HTTPS outside development
     * (cleartext is enabled in the manifest for local dev only).
     */
    const val BASE_URL = "http://10.0.2.2:8080"
}

class ApiException(message: String) : Exception(message)

data class Quote(
    val quoteId: String,
    val estimatedOut: Double,
    val rate: Double,
    val feePercent: Double,
    val bridgeFeeUsd: Double,
    val networkFeeUsd: Double,
    val slippagePercent: Double,
    val etaSeconds: Int,
    val bridge: Boolean,
)

data class BroadcastResult(val txHash: String, val status: String)

/**
 * PLACEHOLDER SIGNER. The wallet has no key management yet, so this builds the JSON
 * "transaction" the backend's mock chain understands. A real wallet builds the
 * chain-specific transaction and signs it with a key held in the Android Keystore;
 * the server only ever receives the signed bytes, never keys.
 */
private object DemoSigner {
    fun sign(
        kind: String, from: String, to: String, tokenId: String,
        toTokenId: String?, amount: Double, amountOut: Double?,
    ): String = JSONObject().apply {
        put("kind", kind)
        put("from", from)
        put("to", to)
        put("token_id", tokenId)
        put("to_token_id", toTokenId)
        put("amount", amount)
        put("amount_out", amountOut)
    }.toString()
}

fun tokenColor(symbol: String): Color = when (symbol) {
    "USDC" -> Color(0xFF2775CA)
    "USDT" -> Color(0xFF26A17B)
    else -> Color(0xFF8A94A6)
}

object AtharaApi {
    private suspend fun request(method: String, path: String, body: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            val conn = URL(ApiConfig.BASE_URL + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 5_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = try { JSONObject(text).optString("error") } catch (e: JSONException) { "" }
                    throw ApiException(msg.ifEmpty { "Server error ($code)" })
                }
                text
            } catch (e: IOException) {
                throw ApiException("Can't reach the server")
            } finally {
                conn.disconnect()
            }
        }

    private inline fun <T> parse(block: () -> T): T =
        try { block() } catch (e: JSONException) { throw ApiException("Unexpected server response") }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun addrQuery() = "evm=${enc(MockData.base.address)}&solana=${enc(MockData.solana.address)}"

    suspend fun portfolio(): List<Token> {
        val text = request("GET", "/v1/portfolio?" + addrQuery())
        return parse {
            val arr = JSONObject(text).getJSONArray("tokens")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val net = MockData.networks.firstOrNull { it.id == o.getString("network") } ?: return@mapNotNull null
                Token(
                    id = o.getString("id"),
                    symbol = o.getString("symbol"),
                    name = o.getString("name"),
                    network = net,
                    balance = o.getDouble("balance"),
                    priceUsd = o.getDouble("price_usd"),
                    change24h = o.getDouble("change_24h"),
                    color = tokenColor(o.getString("symbol")),
                )
            }
        }
    }

    suspend fun history(): List<Tx> {
        val text = request("GET", "/v1/history?" + addrQuery() + "&limit=50")
        return parse {
            val arr = JSONObject(text).getJSONArray("transactions")
            (0 until arr.length()).map { arr.getJSONObject(it).toTx() }
        }
    }

    suspend fun fees(): Map<String, Double> {
        val text = request("GET", "/v1/fees")
        return parse {
            val arr = JSONArray(text)
            (0 until arr.length()).associate { i ->
                val o = arr.getJSONObject(i)
                o.getString("network") to o.getDouble("fee_usd")
            }
        }
    }

    suspend fun quote(from: Token, to: Token, amount: Double): Quote {
        val body = JSONObject()
            .put("from_token_id", from.id)
            .put("to_token_id", to.id)
            .put("amount", amount)
        val text = request("POST", "/v1/quote", body)
        return parse {
            val o = JSONObject(text)
            Quote(
                quoteId = o.getString("quote_id"),
                estimatedOut = o.getDouble("estimated_out"),
                rate = o.getDouble("rate"),
                feePercent = o.getDouble("fee_percent"),
                bridgeFeeUsd = o.getDouble("bridge_fee_usd"),
                networkFeeUsd = o.getDouble("network_fee_usd"),
                slippagePercent = o.getDouble("slippage_percent"),
                etaSeconds = o.getInt("eta_seconds"),
                bridge = o.getBoolean("bridge"),
            )
        }
    }

    suspend fun send(token: Token, to: String, amount: Double): BroadcastResult {
        val from = token.network.address
        return broadcast(
            network = token.network,
            signedTx = DemoSigner.sign("send", from, to, token.id, null, amount, null),
            meta = JSONObject()
                .put("kind", "send").put("from_address", from).put("to_address", to)
                .put("token_id", token.id).put("amount", amount),
        )
    }

    suspend fun swap(from: Token, to: Token, amount: Double, quote: Quote): BroadcastResult {
        val fromAddr = from.network.address
        val toAddr = to.network.address // our own address on the destination network
        return broadcast(
            network = from.network,
            signedTx = DemoSigner.sign("swap", fromAddr, toAddr, from.id, to.id, amount, quote.estimatedOut),
            meta = JSONObject()
                .put("kind", "swap").put("from_address", fromAddr).put("to_address", toAddr)
                .put("token_id", from.id).put("to_token_id", to.id)
                .put("amount", amount).put("amount_out", quote.estimatedOut),
        )
    }

    private suspend fun broadcast(network: Network, signedTx: String, meta: JSONObject): BroadcastResult {
        val body = JSONObject()
            .put("network", network.id)
            .put("signed_tx", signedTx)
            .put("meta", meta)
        val text = request("POST", "/v1/transactions/broadcast", body)
        return parse {
            val o = JSONObject(text)
            BroadcastResult(o.getString("tx_hash"), o.getString("status"))
        }
    }
}

// ---------- history mapping ----------

private fun tokenLabel(id: String): Pair<String, String> {
    val i = id.indexOf('-')
    if (i < 0) return id to ""
    val netId = id.substring(i + 1)
    return id.substring(0, i) to (MockData.networks.firstOrNull { it.id == netId }?.name ?: netId)
}

private fun short(a: String) = if (a.length > 12) a.take(6) + "…" + a.takeLast(4) else a
private fun fmt(x: Double) = String.format(Locale.US, "%,.2f", x)

private fun timeLabel(iso: String, status: String): String {
    val base = try {
        val z = Instant.parse(iso).atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        when (z.toLocalDate()) {
            today -> "Today, " + z.format(DateTimeFormatter.ofPattern("HH:mm"))
            today.minusDays(1) -> "Yesterday"
            else -> z.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        }
    } catch (e: DateTimeParseException) {
        ""
    }
    return when (status) {
        "pending" -> "$base · Pending"
        "failed" -> "$base · Failed"
        else -> base
    }
}

private fun JSONObject.toTx(): Tx {
    val (symbol, netName) = tokenLabel(getString("token_id"))
    val amount = getDouble("amount")
    val cp = short(getString("counterparty"))
    val type: TxType
    val title: String
    val subtitle: String
    val amountText: String
    when (getString("kind")) {
        "received" -> {
            type = TxType.Received; title = "Received $symbol"
            subtitle = "On $netName · From $cp"; amountText = "+${fmt(amount)} $symbol"
        }
        "swapped" -> {
            val (toSym, toNet) = tokenLabel(if (isNull("to_token_id")) "" else getString("to_token_id"))
            type = TxType.Swapped; title = "Swapped"
            subtitle = "$symbol ($netName) → $toSym ($toNet)"; amountText = "-${fmt(amount)} $symbol"
        }
        else -> {
            type = TxType.Sent; title = "Sent $symbol"
            subtitle = "On $netName · To $cp"; amountText = "-${fmt(amount)} $symbol"
        }
    }
    return Tx(type, title, subtitle, amountText, timeLabel(getString("created_at"), getString("status")))
}
