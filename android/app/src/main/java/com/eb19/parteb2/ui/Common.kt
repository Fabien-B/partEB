package com.eb19.parteb2.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

val Grey = Color(0xFF8A8A8A)
val LightGrey = Color(0xFFDDDDDD)

/** Screens narrower than this (phones in portrait) use the compact layout. Tablets (the Go 7: 674 dp in portrait) never do. */
const val COMPACT_WIDTH_DP = 600

/** True on a narrow screen: some screens stack or wrap what sits on one line on a tablet. */
val LocalCompact = staticCompositionLocalOf { false }

/** E-ink shows no shadow: dialogs get a black frame. */
val DialogBorder = Modifier.border(BorderStroke(2.dp, Color.Black), RoundedCornerShape(28.dp))

/** Black on white, no tints, no ripples (each animation frame is a screen refresh on e-ink). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EinkTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Color.Black, onPrimary = Color.White,
        secondary = Color.Black, onSecondary = Color.White,
        primaryContainer = Color.White, onPrimaryContainer = Color.Black,
        secondaryContainer = LightGrey, onSecondaryContainer = Color.Black,
        background = Color.White, onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        surfaceVariant = Color.White, onSurfaceVariant = Color.Black,
        surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
        surfaceContainerLow = Color.White, surfaceContainerLowest = Color.White,
        outline = Color.Black, outlineVariant = Grey,
        error = Color.Black,
    )
    // A phone in portrait gets the compact layout; its system font is usually larger already: no extra 15 %.
    val compact = LocalConfiguration.current.screenWidthDp < COMPACT_WIDTH_DP
    MaterialTheme(colorScheme = colors, typography = if (compact) Typography() else biggerTypography()) {
        CompositionLocalProvider(LocalRippleConfiguration provides null, LocalCompact provides compact, content = content)
    }
}

/** Every text style 15 % larger (line heights too): easier to read on a 7" screen at a music stand. */
private fun biggerTypography(f: Float = 1.15f): Typography {
    val t = Typography()
    fun TextStyle.big() = copy(fontSize = fontSize * f, lineHeight = lineHeight * f)
    return Typography(
        displayLarge = t.displayLarge.big(), displayMedium = t.displayMedium.big(), displaySmall = t.displaySmall.big(),
        headlineLarge = t.headlineLarge.big(), headlineMedium = t.headlineMedium.big(), headlineSmall = t.headlineSmall.big(),
        titleLarge = t.titleLarge.big(), titleMedium = t.titleMedium.big(), titleSmall = t.titleSmall.big(),
        bodyLarge = t.bodyLarge.big(), bodyMedium = t.bodyMedium.big(), bodySmall = t.bodySmall.big(),
        labelLarge = t.labelLarge.big(), labelMedium = t.labelMedium.big(), labelSmall = t.labelSmall.big(),
    )
}

/** A row of buttons; when they do not fit (phone, or many buttons) they wrap onto more lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrapRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // Same as a Row when everything fits; what does not fit goes to a second line instead of off the screen.
    FlowRow(modifier, verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * Rows needed to show [n] badges on [cols] columns filled column first, when [fit] rows fit on the screen:
 * the first column is filled down to the bottom before the next one is used (so a short list is one column),
 * and a list longer than the screen's columns is split evenly and scrolls.
 */
fun columnFirstRows(n: Int, cols: Int, fit: Int): Int =
    if (cols <= 1) n else maxOf((n + cols - 1) / cols, minOf(n, fit.coerceAtLeast(1)))

/** Height of a row of badges (64 dp badge + 8 dp gap), to know how many fit on the screen. */
val BADGE_ROW_DP = 72.dp

/** A plain bordered button. */
@Composable
fun Btn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, bold: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(if (bold) 2.dp else 1.dp, if (enabled) Color.Black else Grey),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.Black, disabledContentColor = Grey),
    ) { Text(text, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1) }
}

/** A button showing an icon (same frame as [Btn]); [description] is read by screen readers. */
@Composable
fun IconBtn(icon: Int, description: String, enabled: Boolean = true, bold: Boolean = false, text: String = "", onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(if (bold) 2.dp else 1.dp, if (enabled) Color.Black else Grey),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(icon), description,
            tint = if (enabled) Color.Black else Grey, modifier = Modifier.size(26.dp))
        if (text.isNotEmpty()) Text(text, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
            modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
}

/** A list of options in a dialog: easier to hit on e-ink than a dropdown. */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    label: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    selected: T? = null,
    message: String = "",
    greyed: (T) -> Boolean = { false },
    note: (T) -> String = { "" },
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogBorder,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        title = { Text(title) },
        text = {
            Column {
                if (message.isNotEmpty()) Text(message, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn {
                    items(options) { o ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(o) }.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                (if (o == selected) "● " else "") + label(o),
                                color = if (greyed(o)) Grey else Color.Black,
                                fontWeight = if (o == selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val n = note(o)
                            if (n.isNotEmpty()) Text(n, color = Grey, style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider(color = LightGrey)
                    }
                }
            }
        },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onOk: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogBorder,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(ok, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { content() }
}

/** The library plus this device's local songs, as the screens show it. */
@Composable
fun shownManifest(lib: com.eb19.parteb2.data.Library): com.eb19.parteb2.model.Manifest? {
    val manifest by lib.manifest.collectAsState()
    val st by lib.state.collectAsState()
    return remember(manifest, st.localSongs) { com.eb19.parteb2.model.withLocalSongs(manifest, st.localSongs) }
}
