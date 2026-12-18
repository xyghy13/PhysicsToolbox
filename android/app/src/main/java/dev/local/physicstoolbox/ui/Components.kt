package dev.local.physicstoolbox.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.home.ToolHelp
import kotlinx.coroutines.CoroutineScope
import java.util.Locale
import kotlin.math.PI

/** Standard frame for a tool screen: title, back, help sheet, demo-mode badge. Keeps the screen on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScaffold(
    tool: ToolID,
    onBack: () -> Unit,
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var showHelp by rememberSaveable { mutableStateOf(false) }
    KeepScreenOn()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(tool.title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back")) }
                },
                actions = {
                    IconButton(onClick = { showHelp = true }) { Icon(Icons.Outlined.Info, tr("How it works")) }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) { padding ->
        val modifier = Modifier.padding(padding).fillMaxSize()
        if (scrolls) {
            Column(
                modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SimulatedBadge()
                content()
            }
        } else {
            Column(modifier) {
                Box(Modifier.padding(horizontal = 16.dp)) { SimulatedBadge() }
                content()
            }
        }
    }
    if (showHelp) ToolHelpSheet(tool) { showHelp = false }
}

@Composable
private fun SimulatedBadge() {
    if (!AppEnvironment.isSimulated) return
    Row(
        Modifier.background(Palette.purple.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.AutoFixHigh, null, tint = Palette.purple, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(tr("Simulated sensor data"), color = Palette.purple, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolHelpSheet(tool: ToolID, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val help = ToolHelp.text(tool)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(tool.icon, null, tint = tool.category.tint)
                Spacer(Modifier.width(10.dp))
                Text(tr(tool.title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            HelpSection(tr("How it works"), tr(help.principle))
            HelpSection(tr("How to use it"), tr(help.usage))
            HelpSection(tr("Accuracy"), tr(help.accuracy))
        }
    }
}

@Composable
private fun HelpSection(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A card section inside a tool. */
@Composable
fun Card(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

/** Big number with unit, for a tool's main reading. */
@Composable
fun BigReadout(value: String, unit: String, caption: String? = null, tint: Color = Color.Unspecified, size: Int = 64) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value, fontSize = size.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(unit, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = (size / 6).dp))
            }
        }
        if (caption != null) Text(caption, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Small labelled value for grids of secondary readings. */
@Composable
fun StatReadout(title: String, value: String, unit: String = "", tint: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/** A grid of [StatReadout]s, `columns` per row. */
@Composable
fun StatGrid(columns: Int = 3, items: List<Stat>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { StatReadout(it.title, it.value, it.unit, it.tint, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

data class Stat(val title: String, val value: String, val unit: String = "", val tint: Color = Color.Unspecified)

@Composable
fun Notice(message: String, warning: Boolean = true, content: @Composable ColumnScope.() -> Unit = {}) {
    Card {
        Row(verticalAlignment = Alignment.Top) {
            Icon(if (warning) Icons.Filled.Warning else Icons.Outlined.Info, null, tint = if (warning) Palette.yellow else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
        content()
    }
}

/**
 * Shows [content] once [permissions] are granted; otherwise a notice with a button to ask, and a
 * link to the app's settings after a refusal. Simulated sensors need no permission.
 */
@Composable
fun RequirePermissions(
    permissions: List<String>,
    message: String,
    needed: Boolean = !AppEnvironment.isSimulated,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    fun granted() = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var isGranted by remember { mutableStateOf(!needed || granted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        asked = true
        // Coarse location alone is enough to start; the tools say when precision is reduced.
        isGranted = granted() || result.values.any { it }
    }
    LaunchedEffect(Unit) {
        if (!isGranted && !asked) launcher.launch(permissions.toTypedArray())
    }
    if (isGranted) {
        content()
    } else {
        Card {
            Row {
                Icon(Icons.Filled.PanTool, null, tint = Palette.orange)
                Spacer(Modifier.width(10.dp))
                Text(message)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { launcher.launch(permissions.toTypedArray()) }) { Text(tr("Allow")) }
                if (asked) {
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }) { Text(tr("Open Settings")) }
                }
            }
        }
    }
}

/** Runs [block] while the screen is at least started; it is cancelled when the app goes to the background. */
@Composable
fun WhileStarted(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() } }
}

@Composable
fun KeepScreenOn() {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/** The display the app is shown on (Context.getDisplay needs API 30). */
fun Context.displayCompat(): android.view.Display? {
    val activity = findActivity() ?: return null
    return if (android.os.Build.VERSION.SDK_INT >= 30) activity.display
    else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** A segmented control choosing one of [options]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {},
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text(label(option), maxLines = 1, fontSize = 13.sp) }
        }
    }
}

/** A labelled value with − and + buttons. */
@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onMinus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(width = 44.dp, height = 36.dp)) { Text("−") }
        Spacer(Modifier.width(4.dp))
        OutlinedButton(onClick = onPlus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(width = 44.dp, height = 36.dp)) { Text("+") }
    }
}

@Composable
fun LabeledSlider(label: String, value: String, position: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold)
        }
        Slider(value = position, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// Number formatting

/** Fixed-point formatting; "—" when not finite. */
fun Double.fixed(digits: Int): String = if (isFinite()) String.format(Locale.ROOT, "%.${digits}f", this).let { if (it.startsWith("-") && it.trim('-', '0', '.') == "") it.drop(1) else it } else "—"
fun Float.fixed(digits: Int): String = toDouble().fixed(digits)
fun Double?.fixedOrDash(digits: Int): String = this?.fixed(digits) ?: "—"

/** Like [fixed], with an explicit + sign for positive values. */
fun Double.signed(digits: Int): String {
    val s = fixed(digits)
    return if (isFinite() && !s.startsWith("-") && s.trim('0', '.') != "") "+$s" else s
}

val Double.degrees: Double get() = this * 180 / PI
val Double.radians: Double get() = this * PI / 180

/** Lets fast sensor updates through to the screen at a lower rate. */
class Throttle(hz: Double) {
    private val interval = 1 / hz
    private var last = Double.NEGATIVE_INFINITY
    fun ready(time: Double): Boolean {
        if (time - last < interval && time >= last) return false
        last = time
        return true
    }
}

object Cardinal {
    fun name(degrees: Double): String {
        var d = degrees % 360
        if (d < 0) d += 360
        return when (Math.round(d / 45).toInt() % 8) {
            0 -> tr("N")
            1 -> tr("NE")
            2 -> tr("E")
            3 -> tr("SE")
            4 -> tr("S")
            5 -> tr("SW")
            6 -> tr("W")
            else -> tr("NW")
        }
    }
}

/** Monotonic seconds. */
fun now(): Double = System.nanoTime() / 1e9
