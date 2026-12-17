package wallet.athara.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wallet.athara.app.data.MockData
import wallet.athara.app.data.Token
import wallet.athara.app.data.Tx
import wallet.athara.app.data.WalletStore
import kotlinx.coroutines.delay
import java.util.Locale
import wallet.athara.app.data.TxType
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors

enum class HomeTab(val label: String, val icon: ImageVector) {
    Wallet("Wallet", Icons.Default.Home),
    Swap("Swap", Icons.Default.Refresh),
    Settings("Settings", Icons.Default.Settings),
}

@Composable
fun MainScaffold(
    onSend: (String?) -> Unit,
    onReceive: () -> Unit,
    onBackup: () -> Unit,
    onRemoveWallet: () -> Unit,
) {
    var tab by remember { mutableStateOf(HomeTab.Wallet) }
    // Keep balances, prices and history fresh while the main screens are visible.
    LaunchedEffect(Unit) {
        while (true) {
            WalletStore.refresh()
            delay(8_000)
        }
    }
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = AtharaColors.Surface) {
                HomeTab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                HomeTab.Wallet -> WalletTab(onSend, onReceive, onSwap = { tab = HomeTab.Swap })
                HomeTab.Swap -> SwapScreen()
                HomeTab.Settings -> SettingsScreen(onBackup, onRemoveWallet)
            }
        }
    }
}

@Composable
private fun WalletTab(onSend: (String?) -> Unit, onReceive: () -> Unit, onSwap: () -> Unit) {
    val ctx = LocalContext.current
    var hidden by remember { mutableStateOf(false) }
    var listTab by remember { mutableIntStateOf(0) }
    val tokens = WalletStore.tokens
    val total = tokens.sumOf { it.valueUsd }
    val dayChange = WalletStore.dayChangePercent

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(MockData.walletName, color = AtharaColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf("EVM" to MockData.base, "SOL" to MockData.solana).forEach { (label, net) ->
                        Surface(
                            onClick = { copyText(ctx, net.address) },
                            color = AtharaColors.SurfaceHigh, shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                "$label ${net.address.shortAddress()}  ⧉",
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 12.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    if (hidden) "••••••" else total.usd(),
                    fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { hidden = !hidden },
                )
                Text(
                    String.format(Locale.US, "%+.2f%% today", dayChange),
                    color = if (dayChange >= 0) AtharaColors.Positive else AtharaColors.Negative, fontSize = 14.sp,
                )
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionButton("Send", Icons.AutoMirrored.Filled.Send) { onSend(null) }
                    ActionButton("Receive", Icons.Default.Add, onReceive)
                    ActionButton("Swap", Icons.Default.Refresh, onSwap)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        item {
            TabRow(
                selectedTabIndex = listTab,
                containerColor = Color.Transparent,
                contentColor = AtharaColors.Accent,
            ) {
                listOf("Tokens", "Activity").forEachIndexed { i, label ->
                    Tab(selected = listTab == i, onClick = { listTab = i }, text = { Text(label) })
                }
            }
        }
        WalletStore.error?.let { err ->
            item { WarningBanner("Couldn't sync with the server ($err). Retrying…") }
        }
        if (WalletStore.loading && tokens.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
        if (listTab == 0) {
            items(tokens) { TokenRow(it, hidden) { onSend(it.id) } }
        } else {
            if (!WalletStore.loading && WalletStore.transactions.isEmpty()) {
                item { Text("No activity yet", color = AtharaColors.TextMuted, modifier = Modifier.padding(16.dp)) }
            }
            items(WalletStore.transactions) { TxRow(it) }
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = AtharaColors.SurfaceHigh),
        ) { Icon(icon, label, tint = AtharaColors.Accent) }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 13.sp)
    }
}

@Composable
private fun TokenRow(t: Token, hidden: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenAvatar(t.symbol, t.color, 44)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${t.symbol} · ${t.network.name}", fontWeight = FontWeight.SemiBold)
            Row {
                Text(t.name, color = AtharaColors.TextMuted, fontSize = 13.sp)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(if (hidden) "••••" else "${t.balance.amount(2)} ${t.symbol}", fontWeight = FontWeight.SemiBold)
            Text(if (hidden) "••••" else t.valueUsd.usd(), color = AtharaColors.TextMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun TxRow(tx: Tx) {
    val (glyph, tint) = when (tx.type) {
        TxType.Sent -> "↑" to AtharaColors.Negative
        TxType.Received -> "↓" to AtharaColors.Positive
        TxType.Swapped -> "⇄" to AtharaColors.Accent
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).background(tint.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(glyph, color = tint, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tx.title, fontWeight = FontWeight.SemiBold)
            Text(tx.subtitle, color = AtharaColors.TextMuted, fontSize = 13.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(tx.amount, fontWeight = FontWeight.SemiBold, color = if (tx.type == TxType.Received) AtharaColors.Positive else AtharaColors.TextPrimary)
            Text(tx.time, color = AtharaColors.TextMuted, fontSize = 13.sp)
        }
    }
}
