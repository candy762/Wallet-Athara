package wallet.athara.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import wallet.athara.app.data.ApiException
import wallet.athara.app.data.AtharaApi
import wallet.athara.app.data.Token
import wallet.athara.app.data.WalletStore
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors

@Composable
fun SendScreen(initialTokenId: String?, onBack: () -> Unit) {
    val tokens = WalletStore.tokens
    if (tokens.isEmpty()) {
        Scaffold(topBar = { AtharaTopBar("Send", onBack) }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (WalletStore.loading) "Loading balances…" else "No balances available. Check your connection.",
                    color = AtharaColors.TextMuted,
                )
            }
        }
        return
    }
    SendContent(tokens, initialTokenId, onBack)
}

@Composable
private fun SendContent(tokens: List<Token>, initialTokenId: String?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tokenId by remember { mutableStateOf(tokens.firstOrNull { it.id == initialTokenId }?.id ?: tokens.first().id) }
    // Look the token up on every recomposition so balances stay fresh after background refreshes.
    val token = tokens.firstOrNull { it.id == tokenId } ?: tokens.first()
    var to by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sentHash by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val amount = amountText.toDoubleOrNull()
    val toValid = token.network.isValidAddress(to)
    val amountValid = amount != null && amount > 0 && amount <= token.balance
    val feeText = WalletStore.feeUsd(token.network)?.fee() ?: "…"

    Scaffold(topBar = { AtharaTopBar("Send", onBack) }) { pad ->
        if (sentHash != null) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))
                Text("✓", fontSize = 64.sp, color = AtharaColors.Positive)
                Text("Transaction submitted", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "$amountText ${token.symbol} to ${to.shortAddress()} on ${token.network.name}\n" +
                        "Pending confirmation · ${sentHash!!.shortAddress()}\n(demo signer, nothing real was broadcast)",
                    color = AtharaColors.TextMuted, modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                PrimaryButton("Done", onBack)
            }
            return@Scaffold
        }

        Column(
            Modifier.padding(pad).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AtharaCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Asset", color = AtharaColors.TextMuted, fontSize = 13.sp)
                        Text("Balance: ${token.balance.amount(2)} ${token.symbol} on ${token.network.name}", fontSize = 13.sp)
                    }
                    TokenPicker(token, tokens) { picked ->
                        if (picked.network.id != token.network.id) to = ""
                        tokenId = picked.id
                    }
                }
            }
            OutlinedTextField(
                value = to,
                onValueChange = { to = it.trim() },
                label = { Text("Recipient address") },
                placeholder = { Text(token.network.addressHint) },
                singleLine = true,
                isError = to.isNotEmpty() && !toValid,
                supportingText = { if (to.isNotEmpty() && !toValid) Text("Enter a valid ${token.network.name} address") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (${token.symbol})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = amountText.isNotEmpty() && !amountValid,
                supportingText = {
                    when {
                        amountText.isNotEmpty() && !amountValid -> Text("Amount exceeds balance")
                        amount != null -> Text("≈ ${(amount * token.priceUsd).usd()}")
                    }
                },
                trailingIcon = { TextButton({ amountText = token.balance.amount(2) }) { Text("Max") } },
                modifier = Modifier.fillMaxWidth(),
            )
            AtharaCard {
                Row {
                    Text("Network fee", color = AtharaColors.TextMuted, modifier = Modifier.weight(1f))
                    Text("~ $feeText")
                }
            }
            error?.let { Text(it, color = AtharaColors.Negative, fontSize = 14.sp) }
            PrimaryButton("Review", { error = null; confirm = true }, enabled = toValid && amountValid)
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { if (!sending) confirm = false },
            title = { Text("Confirm send") },
            text = { Text("Send $amountText ${token.symbol} on ${token.network.name} to ${to.shortAddress()}?\nFee ~ $feeText") },
            confirmButton = {
                TextButton(
                    enabled = !sending,
                    onClick = {
                        sending = true
                        scope.launch {
                            try {
                                sentHash = AtharaApi.send(token, to, amount ?: 0.0).txHash
                                confirm = false
                                WalletStore.refresh()
                            } catch (e: ApiException) {
                                confirm = false
                                error = e.message
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text(if (sending) "Sending…" else "Confirm") }
            },
            dismissButton = { TextButton({ confirm = false }, enabled = !sending) { Text("Cancel") } },
        )
    }
}
