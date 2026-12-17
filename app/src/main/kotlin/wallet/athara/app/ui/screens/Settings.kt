package wallet.athara.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wallet.athara.app.data.MockData
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors

@Composable
fun SettingsScreen(onBackup: () -> Unit, onRemoveWallet: () -> Unit) {
    var appLock by remember { mutableStateOf(true) }
    var biometrics by remember { mutableStateOf(true) }
    var confirmRemove by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))

        Surface(color = AtharaColors.Surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
            Column {
                SettingRow("Wallet name", MockData.walletName)
                SettingRow("Backup recovery phrase", "Reveal and write down your 12 words", onClick = onBackup) { Text("›") }
            }
        }
        Surface(color = AtharaColors.Surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
            Column {
                SettingRow("App lock", "Require PIN to open") { Switch(appLock, { appLock = it }) }
                SettingRow("Biometrics", "Unlock with fingerprint or face") { Switch(biometrics, { biometrics = it }) }
            }
        }
        Surface(color = AtharaColors.Surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
            Column {
                SettingRow("Networks", "Base, Arbitrum, Optimism, Solana") { Text("›") }
                SettingRow("Currency", "USD") { Text("›") }
            }
        }
        Surface(color = AtharaColors.Surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
            Column {
                SettingRow("About", "Athara Wallet 1.0 · wallet.athara.app")
                SettingRow("Remove wallet", "Erase this wallet from the device", onClick = { confirmRemove = true }) {
                    Text("Remove", color = AtharaColors.Negative)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove wallet?") },
            text = { Text("Without your recovery phrase you will lose access to your funds.") },
            confirmButton = {
                TextButton({ confirmRemove = false; onRemoveWallet() }) {
                    Text("Remove", color = AtharaColors.Negative)
                }
            },
            dismissButton = { TextButton({ confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun BackupPhraseScreen(onBack: () -> Unit) {
    var revealed by remember { mutableStateOf(false) }
    Scaffold(topBar = { AtharaTopBar("Recovery phrase", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WarningBanner("Make sure nobody is watching. Never share this phrase or enter it on a website.")
            PhraseGrid(MockData.mnemonic, revealed)
            PrimaryButton(if (revealed) "Hide phrase" else "Reveal phrase", { revealed = !revealed })
        }
    }
}
