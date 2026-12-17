package wallet.athara.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wallet.athara.app.data.MockData
import wallet.athara.app.data.WalletStore
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors
import kotlin.random.Random

@Composable
fun ReceiveScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var network by remember { mutableStateOf(MockData.networks.first()) }
    val assets = WalletStore.tokens.filter { it.network == network }.map { it.symbol }.distinct()
        .joinToString(" and ").ifEmpty { "supported stablecoins" }

    Scaffold(topBar = { AtharaTopBar("Receive", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 20.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MockData.networks.forEach { n ->
                    FilterChip(
                        selected = n == network,
                        onClick = { network = n },
                        label = { Text(n.name) },
                    )
                }
            }
            Box(Modifier.background(Color.White, RoundedCornerShape(20.dp)).padding(16.dp)) {
                FakeQr(network.address, Modifier.size(220.dp))
            }
            Text(
                network.address,
                textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 22.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            WarningBanner("Only send $assets on ${network.name} to this address. Assets sent on another network may be lost.")
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                SecondaryButton("Copy", { copyText(ctx, network.address) }, Modifier.weight(1f))
                PrimaryButton("Share", {
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, network.address)
                    }
                    ctx.startActivity(Intent.createChooser(i, "Share address"))
                }, Modifier.weight(1f))
            }
        }
    }
}

/**
 * Placeholder QR look-alike (finder squares + pseudo-random modules). It is NOT
 * scannable. Swap for a real encoder (e.g. ZXing) when wiring up the backend.
 */
@Composable
fun FakeQr(data: String, modifier: Modifier = Modifier) {
    val n = 25
    val modules = remember(data) {
        val r = Random(data.hashCode())
        Array(n) { BooleanArray(n) { r.nextBoolean() } }
    }
    fun finderDark(fr: Int, fc: Int): Boolean =
        if (fr < 0 || fc < 0 || fr > 6 || fc > 6) false
        else fr == 0 || fr == 6 || fc == 0 || fc == 6 || (fr in 2..4 && fc in 2..4)

    Canvas(modifier) {
        val cell = size.width / n
        for (row in 0 until n) for (col in 0 until n) {
            val dark = when {
                row < 8 && col < 8 -> finderDark(row, col)
                row < 8 && col >= n - 8 -> finderDark(row, col - (n - 7))
                row >= n - 8 && col < 8 -> finderDark(row - (n - 7), col)
                else -> modules[row][col]
            }
            if (dark) drawRect(Color.Black, Offset(col * cell, row * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
