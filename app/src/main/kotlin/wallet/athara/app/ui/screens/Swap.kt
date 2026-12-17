package wallet.athara.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import wallet.athara.app.data.ApiException
import wallet.athara.app.data.AtharaApi
import wallet.athara.app.data.Quote
import wallet.athara.app.data.Token
import wallet.athara.app.data.WalletStore
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors

@Composable
fun SwapScreen() {
    val tokens = WalletStore.tokens
    if (tokens.size < 2) {
        Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
            Text(
                if (WalletStore.loading) "Loading balances…" else "No balances available. Check your connection.",
                color = AtharaColors.TextMuted,
            )
        }
        return
    }
    SwapContent(tokens)
}

@Composable
private fun SwapContent(tokens: List<Token>) {
    val scope = rememberCoroutineScope()
    var fromId by remember { mutableStateOf(tokens.firstOrNull { it.id == "USDC-base" }?.id ?: tokens.first().id) }
    var toId by remember { mutableStateOf(tokens.firstOrNull { it.id == "USDT-solana" }?.id ?: tokens.last().id) }
    val from = tokens.firstOrNull { it.id == fromId } ?: tokens.first()
    val to = tokens.firstOrNull { it.id == toId } ?: tokens.last()

    var amountText by remember { mutableStateOf("") }
    var quote by remember { mutableStateOf<Quote?>(null) }
    var quoting by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var doneHash by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val amount = amountText.toDoubleOrNull()
    val valid = amount != null && amount > 0 && amount <= from.balance && from.id != to.id

    // Live quote from the backend, debounced while the user types.
    LaunchedEffect(from.id, to.id, amount) {
        quote = null
        error = null
        if (amount == null || amount <= 0 || from.id == to.id) {
            quoting = false
            return@LaunchedEffect
        }
        quoting = true
        delay(400)
        try {
            quote = AtharaApi.quote(from, to, amount)
        } catch (e: ApiException) {
            error = e.message
        } finally {
            quoting = false
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Swap & Bridge", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))

        AtharaCard {
            Text("You pay", color = AtharaColors.TextMuted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; doneHash = null },
                    placeholder = { Text("0.0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TokenPicker(from, tokens) { picked ->
                    if (picked.id == toId) toId = fromId
                    fromId = picked.id
                }
            }
            Text("Balance: ${from.balance.amount(2)} ${from.symbol} on ${from.network.name}", color = AtharaColors.TextMuted, fontSize = 13.sp)
        }

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FilledIconButton(onClick = { val t = fromId; fromId = toId; toId = t }) {
                Icon(Icons.Default.Refresh, "Flip")
            }
        }

        AtharaCard {
            Text("You receive (estimated)", color = AtharaColors.TextMuted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    quote?.estimatedOut?.amount(4) ?: if (quoting) "…" else "0.0",
                    fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                TokenPicker(to, tokens) { picked ->
                    if (picked.id == fromId) fromId = toId
                    toId = picked.id
                }
            }
        }

        val q = quote
        AtharaCard {
            val crossNetwork = from.network.id != to.network.id
            DetailRow("Route", if (crossNetwork) "Bridge ${from.network.name} → ${to.network.name}" else "Swap on ${from.network.name}")
            DetailRow("Rate", if (q != null) "1 ${from.symbol} ≈ ${q.rate.amount(4)} ${to.symbol}" else "—")
            DetailRow("Slippage", if (q != null) "${q.slippagePercent.amount(2)}%" else "—")
            DetailRow(
                "Fee",
                when {
                    q == null -> "—"
                    q.bridge -> "${q.feePercent.amount(2)}% + ${q.bridgeFeeUsd.fee()} bridge"
                    else -> "${q.feePercent.amount(2)}%"
                },
            )
            DetailRow("Network fee", if (q != null) "~ ${q.networkFeeUsd.fee()}" else "—")
            DetailRow(
                "Estimated time",
                when {
                    q == null -> "—"
                    q.etaSeconds >= 60 -> "~${q.etaSeconds / 60} min"
                    else -> "~${q.etaSeconds} sec"
                },
            )
        }

        error?.let { Text(it, color = AtharaColors.Negative, fontSize = 14.sp) }
        doneHash?.let { Text("Swap submitted, pending confirmation (demo signer).", color = AtharaColors.Positive) }
        PrimaryButton("Review swap", { confirm = true }, enabled = valid && q != null && !submitting)
        Spacer(Modifier.height(16.dp))
    }

    val q = quote
    if (confirm && q != null) {
        AlertDialog(
            onDismissRequest = { if (!submitting) confirm = false },
            title = { Text("Confirm swap") },
            text = {
                Text(
                    "Swap $amountText ${from.symbol} on ${from.network.name} for about " +
                        "${q.estimatedOut.amount(4)} ${to.symbol} on ${to.network.name}?",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !submitting,
                    onClick = {
                        submitting = true
                        scope.launch {
                            try {
                                doneHash = AtharaApi.swap(from, to, amount ?: 0.0, q).txHash
                                amountText = ""
                                confirm = false
                                WalletStore.refresh()
                            } catch (e: ApiException) {
                                confirm = false
                                error = e.message
                            } finally {
                                submitting = false
                            }
                        }
                    },
                ) { Text(if (submitting) "Submitting…" else "Confirm") }
            },
            dismissButton = { TextButton({ confirm = false }, enabled = !submitting) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = AtharaColors.TextMuted, modifier = Modifier.weight(1f))
        Text(value)
    }
}
