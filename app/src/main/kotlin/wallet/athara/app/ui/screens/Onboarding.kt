package wallet.athara.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wallet.athara.app.data.MockData
import wallet.athara.app.ui.*
import wallet.athara.app.ui.theme.AtharaColors

@Composable
fun WelcomeScreen(onCreate: () -> Unit, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(96.dp).background(AtharaColors.Accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("A", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(24.dp))
        Text("Athara Wallet", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Your keys. Your crypto.\nA simple non-custodial wallet.",
            color = AtharaColors.TextMuted, textAlign = TextAlign.Center, lineHeight = 22.sp,
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Create a new wallet", onCreate)
        Spacer(Modifier.height(12.dp))
        SecondaryButton("I already have a wallet", onImport)
    }
}

@Composable
fun CreateWalletScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val words = MockData.mnemonic
    var step by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    val quizIndex = 3
    val options = remember { listOf(words[quizIndex], words[7], words[10]).shuffled() }

    Scaffold(
        topBar = {
            AtharaTopBar(
                if (step == 0) "Recovery phrase" else "Verify phrase",
                onBack = { if (step == 1) step = 0 else onBack() },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (step == 0) {
                Text(
                    "Write down these 12 words in order and keep them offline. They are the only way to recover your wallet.",
                    color = AtharaColors.TextMuted, lineHeight = 21.sp,
                )
                WarningBanner("Never share your phrase. Anyone with it can take your funds. Athara can't recover it for you.")
                PhraseGrid(words, revealed)
                TextButton(onClick = { revealed = !revealed }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (revealed) "Hide phrase" else "Tap to reveal")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saved, { saved = it })
                    Text("I have saved my recovery phrase", fontSize = 14.sp)
                }
                PrimaryButton("Continue", { step = 1 }, enabled = saved && revealed)
            } else {
                Text("Which word is #${quizIndex + 1} in your phrase?", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                options.forEach { opt ->
                    SecondaryButton(opt, {
                        if (opt == words[quizIndex]) onDone() else wrong = true
                    })
                }
                if (wrong) Text("That's not right. Go back and check your phrase.", color = AtharaColors.Negative)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ImportWalletScreen(onBack: () -> Unit, onDone: () -> Unit) {
    var phrase by remember { mutableStateOf("") }
    val count = phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
    val valid = count in setOf(12, 15, 18, 24)

    Scaffold(topBar = { AtharaTopBar("Import wallet", onBack) }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Enter your 12, 15, 18 or 24 word recovery phrase, separated by spaces.", color = AtharaColors.TextMuted)
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it.lowercase() },
                modifier = Modifier.fillMaxWidth().height(160.dp),
                placeholder = { Text("word1 word2 word3 …") },
                supportingText = { Text("$count words") },
            )
            WarningBanner("Only enter your phrase on a device you trust. Athara never sends it anywhere.")
            PrimaryButton("Import", onDone, enabled = valid)
        }
    }
}
