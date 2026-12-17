package wallet.athara.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import wallet.athara.app.ui.screens.*
import wallet.athara.app.ui.theme.AtharaTheme

sealed interface Screen {
    data object Welcome : Screen
    data object Create : Screen
    data object Import : Screen
    data object Main : Screen
    data class Send(val tokenId: String?) : Screen
    data object Receive : Screen
    data object Backup : Screen
}

@Composable
fun AtharaApp() {
    AtharaTheme {
        val stack = remember { mutableStateListOf<Screen>(Screen.Welcome) }
        fun push(s: Screen) { stack.add(s) }
        fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
        fun reset(s: Screen) { stack.clear(); stack.add(s) }

        BackHandler(enabled = stack.size > 1) { pop() }

        Surface(Modifier.fillMaxSize(), color = AtharaThemeBackground) {
            when (val s = stack.last()) {
                Screen.Welcome -> WelcomeScreen({ push(Screen.Create) }, { push(Screen.Import) })
                Screen.Create -> CreateWalletScreen(::pop) { reset(Screen.Main) }
                Screen.Import -> ImportWalletScreen(::pop) { reset(Screen.Main) }
                Screen.Main -> MainScaffold(
                    onSend = { push(Screen.Send(it)) },
                    onReceive = { push(Screen.Receive) },
                    onBackup = { push(Screen.Backup) },
                    onRemoveWallet = { reset(Screen.Welcome) },
                )
                is Screen.Send -> SendScreen(s.tokenId, ::pop)
                Screen.Receive -> ReceiveScreen(::pop)
                Screen.Backup -> BackupPhraseScreen(::pop)
            }
        }
    }
}

private val AtharaThemeBackground = wallet.athara.app.ui.theme.AtharaColors.Background
