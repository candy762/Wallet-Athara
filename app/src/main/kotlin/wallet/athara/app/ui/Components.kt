package wallet.athara.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wallet.athara.app.data.Token
import wallet.athara.app.ui.theme.AtharaColors
import java.util.Locale

fun Double.usd(): String = "\$" + String.format(Locale.US, "%,.2f", this)
fun Double.amount(maxDecimals: Int = 4): String =
    String.format(Locale.US, "%,.${maxDecimals}f", this).trimEnd('0').trimEnd('.')
fun Double.fee(): String = "\$" + (if (this < 0.01) String.format(Locale.US, "%.3f", this) else String.format(Locale.US, "%.2f", this))
fun String.shortAddress(): String = take(6) + "…" + takeLast(4)

fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Athara", text))
    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AtharaTopBar(title: String, onBack: (() -> Unit)?) {
    CenterAlignedTopAppBar(
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent),
    )
}

@Composable
fun AtharaCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier, color = AtharaColors.Surface, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun TokenAvatar(symbol: String, color: Color, size: Int = 40) {
    Box(
        Modifier.size(size.dp).background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size / 2.4).sp)
    }
}

@Composable
fun TokenPicker(selected: Token, tokens: List<Token>, onSelect: (Token) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            color = AtharaColors.SurfaceHigh,
            shape = RoundedCornerShape(14.dp),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TokenAvatar(selected.symbol, selected.color, 28)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(selected.symbol, fontWeight = FontWeight.SemiBold)
                    Text(selected.network.name, fontSize = 11.sp, color = AtharaColors.TextMuted)
                }
                Icon(Icons.Default.KeyboardArrowDown, null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            tokens.forEach { t ->
                DropdownMenuItem(
                    text = { Text("${t.symbol} on ${t.network.name}  ·  ${t.balance.amount(2)}") },
                    leadingIcon = { TokenAvatar(t.symbol, t.color, 24) },
                    onClick = { onSelect(t); open = false },
                )
            }
        }
    }
}

@Composable
fun PhraseGrid(words: List<String>, revealed: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        words.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { col, word ->
                    val n = row * 2 + col + 1
                    Surface(
                        modifier = Modifier.weight(1f),
                        color = AtharaColors.Surface,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("$n", color = AtharaColors.TextMuted, modifier = Modifier.width(24.dp))
                            Text(if (revealed) word else "•••••", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WarningBanner(text: String) {
    Surface(color = AtharaColors.Warning.copy(alpha = 0.12f), shape = RoundedCornerShape(14.dp)) {
        Text(text, Modifier.padding(14.dp), color = AtharaColors.Warning, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = AtharaColors.TextMuted, fontSize = 13.sp)
        }
        trailing()
    }
}
