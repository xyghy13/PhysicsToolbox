package dev.local.physicstoolbox.tools

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.core.physics.Photometry
import dev.local.physicstoolbox.core.physics.RGBColor
import dev.local.physicstoolbox.core.signal.LowPassFilter
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.CameraFeed
import dev.local.physicstoolbox.sensors.CameraReading
import dev.local.physicstoolbox.sensors.LightSensorService
import dev.local.physicstoolbox.sensors.TorchStrobe
import dev.local.physicstoolbox.ui.BigReadout
import dev.local.physicstoolbox.ui.ButtonRow
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.ChartSeries
import dev.local.physicstoolbox.ui.LabeledSwitch
import dev.local.physicstoolbox.ui.LiveChart
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.RecordControls
import dev.local.physicstoolbox.ui.Recorder
import dev.local.physicstoolbox.ui.RequirePermissions
import dev.local.physicstoolbox.ui.Segmented
import dev.local.physicstoolbox.ui.Stat
import dev.local.physicstoolbox.ui.StatGrid
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.WhileStarted
import dev.local.physicstoolbox.ui.displayCompat
import dev.local.physicstoolbox.ui.findActivity
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.fixedOrDash
import dev.local.physicstoolbox.ui.tr
import dev.local.physicstoolbox.ui.trf
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

private val cameraPermission = listOf(Manifest.permission.CAMERA)

/** Camera picture with a permission prompt and a corner button to switch cameras. */
@Composable
fun CameraBox(
    height: Int,
    front: Boolean,
    onSwitch: (() -> Unit)?,
    daylight: Boolean = false,
    crosshair: Boolean = false,
    onReading: (CameraReading) -> Unit,
) {
    RequirePermissions(cameraPermission, tr("Camera access is off. Allow it to measure with the camera.")) {
        Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
            CameraFeed(Modifier.fillMaxSize(), front, daylight, onReading)
            if (crosshair) Box(Modifier.align(Alignment.Center).size(36.dp).shadow(2.dp).border(2.dp, Color.White))
            if (onSwitch != null) {
                FilledTonalIconButton(onClick = onSwitch, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    Icon(Icons.Filled.Cameraswitch, tr("Switch camera"))
                }
            }
        }
    }
}

// Light meter

class LightMeterModel {
    enum class Source { SENSOR, CAMERA }

    var source by mutableStateOf(if (LightSensorService.isAvailable || AppEnvironment.isSimulated) Source.SENSOR else Source.CAMERA)
        private set
    var front by mutableStateOf(false)
    var hold by mutableStateOf(false)
    var cameraFactor by mutableDoubleStateOf(AppSettings.calibration("light.factor", 1.0))
        private set
    var sensorFactor by mutableDoubleStateOf(AppSettings.calibration("light.sensorFactor", 1.0))
        private set
    var lux by mutableStateOf<Double?>(null)
        private set
    /** Illuminance without the calibration factor. */
    var rawLux by mutableStateOf<Double?>(null)
        private set
    var ev by mutableStateOf<Double?>(null)
        private set
    var camera by mutableStateOf<CameraReading?>(null)
        private set
    var minLux by mutableDoubleStateOf(Double.POSITIVE_INFINITY)
        private set
    var maxLux by mutableDoubleStateOf(0.0)
        private set
    val times = mutableStateListOf<Double>()
    val values = mutableStateListOf<Double>()
    private val smoothing = LowPassFilter(0.4, 0.1)
    private val start = System.nanoTime()
    val recorder = Recorder("light", listOf("illuminance (lx)", "EV100"))

    val factor get() = if (source == Source.SENSOR) sensorFactor else cameraFactor

    fun changeSource(s: Source) {
        source = s
        smoothing.reset()
        resetStats()
    }

    fun receiveSensor(raw: Double) {
        if (hold || source != Source.SENSOR) return
        store(raw, max(raw, 0.01).let { Photometry.ev100(it) })
    }

    fun receiveCamera(r: CameraReading) {
        if (hold || source != Source.CAMERA) return
        camera = r
        val e = r.sceneEV100
        store(Photometry.illuminance(e), e)
    }

    private fun store(raw: Double, e: Double) {
        rawLux = raw
        // Smooth in the log domain: light levels span many decades.
        val smoothed = 2.0.pow(smoothing(log2(max(raw, 0.01))))
        val value = smoothed * factor
        lux = value
        ev = e
        minLux = min(minLux, value)
        maxLux = max(maxLux, value)
        val t = (System.nanoTime() - start) / 1e9
        times.add(t)
        values.add(value)
        if (times.size > 600) { times.removeAt(0); values.removeAt(0) }
        recorder.append(t, value, e)
    }

    fun calibrate(reference: Double) {
        val raw = rawLux ?: return
        if (raw <= 0 || reference <= 0) return
        setFactor(reference / raw)
    }

    fun setFactor(f: Double) {
        if (source == Source.SENSOR) {
            sensorFactor = f
            AppSettings.setCalibration("light.sensorFactor", f)
        } else {
            cameraFactor = f
            AppSettings.setCalibration("light.factor", f)
        }
    }

    fun resetStats() {
        minLux = Double.POSITIVE_INFINITY
        maxLux = 0.0
    }

    companion object {
        fun comparison(lux: Double): String = when {
            lux < 10 -> tr("Dark: twilight or a dim room")
            lux < 100 -> tr("Dim: living room at night")
            lux < 300 -> tr("Home lighting")
            lux < 750 -> tr("Office or classroom lighting")
            lux < 2000 -> tr("Bright workspace or overcast day")
            lux < 20_000 -> tr("Daylight in the shade")
            else -> tr("Direct sunlight")
        }

        fun format(lux: Double): String = when {
            lux >= 1000 -> {
                val digits = 10.0.pow(kotlin.math.floor(kotlin.math.log10(lux)) - 2)
                (round(lux / digits) * digits).fixed(0)
            }
            lux < 10 -> lux.fixed(1)
            else -> lux.fixed(0)
        }

        fun shutter(seconds: Double) = if (seconds >= 0.5) seconds.fixed(1) else "1/" + (1 / seconds).fixed(0)
    }
}

@Composable
fun LightMeterTool(onBack: () -> Unit) {
    val model = remember { LightMeterModel() }
    var showCalibration by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf("500") }
    if (model.source == LightMeterModel.Source.SENSOR) {
        WhileStarted(model.source) { LightSensorService.lux().collect { (_, l) -> model.receiveSensor(l) } }
    }
    ToolScaffold(ToolID.LIGHT_METER, onBack) {
        Card {
            if (LightSensorService.isAvailable || AppEnvironment.isSimulated) {
                Segmented(LightMeterModel.Source.entries, model.source, { if (it == LightMeterModel.Source.SENSOR) tr("Light sensor") else tr("Camera") }) { model.changeSource(it) }
            }
            if (model.source == LightMeterModel.Source.CAMERA) {
                CameraBox(150, model.front, onSwitch = { model.front = !model.front }) { model.receiveCamera(it) }
            } else {
                Caption(tr("The sensor is beside the front camera: face the screen toward the light and keep your hand off the top edge."))
            }
            BigReadout(
                model.lux?.let { LightMeterModel.format(it) } ?: "—", "lx",
                caption = if (model.source == LightMeterModel.Source.SENSOR) tr("Illuminance") else tr("Illuminance (estimate)"),
            )
            model.lux?.let { Caption(LightMeterModel.comparison(it)) }
        }
        Card {
            val r = model.camera
            val stats = mutableListOf(
                Stat("EV100", model.ev.fixedOrDash(1)),
                Stat(tr("Min"), if (model.minLux.isFinite()) LightMeterModel.format(model.minLux) else "—", "lx"),
                Stat(tr("Max"), if (model.maxLux > 0) LightMeterModel.format(model.maxLux) else "—", "lx"),
            )
            if (model.source == LightMeterModel.Source.CAMERA) {
                stats += listOf(
                    Stat("ISO", r?.iso?.fixed(0) ?: "—"),
                    Stat(tr("Shutter"), r?.let { LightMeterModel.shutter(it.exposureDuration) } ?: "—", "s"),
                    Stat(tr("Aperture"), r?.let { "f/" + it.aperture.fixed(1) } ?: "—"),
                )
            }
            StatGrid(3, stats)
            if (model.source == LightMeterModel.Source.SENSOR) {
                LightSensorService.maximumRange?.let { Caption(trf("Sensor range up to %s lx.", LightMeterModel.format(it.toDouble()))) }
            }
        }
        Card {
            LiveChart(listOf(ChartSeries("lx", Palette.yellow, model.times.toDoubleArray(), model.values.toDoubleArray())), yLabel = "lx")
        }
        Card {
            ButtonRow {
                HoldChip(model.hold) { model.hold = it }
                OutlinedButton(onClick = model::resetStats) { Text(tr("Reset min/max")) }
                OutlinedButton(onClick = { showCalibration = !showCalibration }) {
                    Icon(Icons.Filled.Tune, null)
                    Text(" " + tr("Calibrate"))
                }
            }
        }
        if (showCalibration) {
            Card(tr("Calibration")) {
                OutlinedTextField(
                    reference, { reference = it }, label = { Text(tr("Reference reading")) }, suffix = { Text("lx") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { reference.replace(',', '.').toDoubleOrNull()?.let(model::calibrate) }) { Text(tr("Match the current reading")) }
                Row(Modifier.fillMaxWidth()) {
                    Text(tr("Factor"), Modifier.weight(1f))
                    Text(model.factor.fixed(3))
                }
                TextButton(onClick = { model.setFactor(1.0) }) { Text(tr("Restore default")) }
                Caption(tr("Hold the phone next to a lux meter, aimed the same way, enter its reading and tap Match."))
            }
        }
        Card { RecordControls(model.recorder) }
    }
}

// Colour meter

class ColorMeterModel {
    var daylight by mutableStateOf(true)
    var hold by mutableStateOf(false)
    var front by mutableStateOf(false)
    var color by mutableStateOf<RGBColor?>(null)
        private set
    private val r = LowPassFilter(0.25, 0.1)
    private val g = LowPassFilter(0.25, 0.1)
    private val b = LowPassFilter(0.25, 0.1)

    fun receive(reading: CameraReading) {
        if (hold) return
        val c = reading.centerColor
        color = RGBColor(r(c.red), g(c.green), b(c.blue))
    }
}

@Composable
fun ColorMeterTool(onBack: () -> Unit) {
    val model = remember { ColorMeterModel() }
    val context = LocalContext.current
    var copied by remember { mutableStateOf<String?>(null) }
    ToolScaffold(ToolID.COLOR_METER, onBack) {
        Card { CameraBox(220, model.front, onSwitch = { model.front = !model.front }, daylight = model.daylight, crosshair = true) { model.receive(it) } }
        model.color?.let { c ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(
                        Modifier.size(90.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(c.red.toFloat().coerceIn(0f, 1f), c.green.toFloat().coerceIn(0f, 1f), c.blue.toFloat().coerceIn(0f, 1f)))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c.hex, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 30.sp)
                        OutlinedButton(onClick = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("colour", c.hex))
                            copied = c.hex
                        }) {
                            Icon(if (copied == c.hex) Icons.Filled.Check else Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                            Text(" " + if (copied == c.hex) tr("Copied") else tr("Copy"))
                        }
                    }
                }
                val (r8, g8, b8) = c.rgb8
                val (hue, saturation, value) = c.hsv
                StatGrid(
                    3,
                    listOf(
                        Stat("R", "$r8", tint = Palette.axisX), Stat("G", "$g8", tint = Palette.axisY), Stat("B", "$b8", tint = Palette.axisZ),
                        Stat(tr("Hue"), hue.fixed(0), "°"), Stat(tr("Saturation"), (saturation * 100).fixed(0), "%"), Stat(tr("Brightness"), (value * 100).fixed(0), "%"),
                    ),
                )
                StatGrid(
                    2,
                    listOf(
                        Stat(tr("Colour temperature"), c.correlatedColorTemperature?.takeIf { it in 1500.0..15_000.0 }?.fixed(0) ?: "—", "K"),
                        Stat(tr("Chromaticity x, y"), c.chromaticity?.let { "${it.first.fixed(3)}, ${it.second.fixed(3)}" } ?: "—"),
                    ),
                )
            }
        }
        Card {
            LabeledSwitch(tr("Fixed daylight white balance"), model.daylight) { model.daylight = it }
            Caption(tr("On: colours of lights and surfaces are measured as they are. Off: the camera corrects colour casts like your eyes do."))
            HoldChip(model.hold) { model.hold = it }
        }
    }
}

// Stroboscope

@Composable
fun StroboscopeTool(onBack: () -> Unit) {
    val context = LocalContext.current
    val strobe = remember { TorchStrobe(context) }
    val hasTorch = strobe.isAvailable && !AppEnvironment.isSimulated
    var frequency by remember { mutableDoubleStateOf(5.0) }
    var duty by remember { mutableDoubleStateOf(0.15) }
    var running by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(hasTorch) }
    val refresh = remember { context.displayCompat()?.refreshRate?.toDouble() ?: 60.0 }
    // The screen needs a few frames per flash; the torch switches in a few milliseconds.
    val maxFrequency = if (torch) 25.0 else min(30.0, round(refresh / 4))
    DisposableEffect(Unit) { onDispose { strobe.stop() } }
    LaunchedEffect(running, frequency, duty, torch) {
        strobe.frequency = frequency
        strobe.duty = duty
        if (running && torch) strobe.start() else strobe.stop()
    }
    WhileStarted { try { kotlinx.coroutines.awaitCancellation() } finally { running = false; strobe.stop() } }

    ToolScaffold(ToolID.STROBOSCOPE, onBack) {
        Card {
            BigReadout(frequency.fixed(2), "Hz", caption = tr("Flash rate"))
            Text(
                trf("%s rpm · %s ms per flash", (frequency * 60).fixed(0), (1000 / frequency).fixed(1)),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Button(
                onClick = { running = !running }, modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = if (running) ButtonDefaults.buttonColors(containerColor = Palette.red) else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (running) Icons.Filled.Stop else Icons.Filled.Bolt, null)
                Text(" " + if (running) tr("Stop") else tr("Start"))
            }
        }
        Card(tr("Frequency")) {
            Slider(frequency.toFloat(), { frequency = it.toDouble() }, valueRange = 0.5f..maxFrequency.toFloat())
            ButtonRow {
                OutlinedButton(onClick = { frequency = max(0.5, frequency / 2) }) { Text("÷2") }
                OutlinedButton(onClick = { frequency = max(0.5, frequency - 0.1) }) { Text("−0.1") }
                OutlinedButton(onClick = { frequency = min(maxFrequency, frequency + 0.1) }) { Text("+0.1") }
                OutlinedButton(onClick = { frequency = min(maxFrequency, frequency * 2) }) { Text("×2") }
            }
            Row(Modifier.fillMaxWidth()) {
                Text(tr("Flash length"), Modifier.weight(1f))
                Text("${(duty * 100).fixed(0)} %")
            }
            Slider(duty.toFloat(), { duty = it.toDouble() }, valueRange = 0.05f..0.5f)
        }
        Card(tr("Light")) {
            Segmented(listOf(true, false), torch, { if (it) tr("Torch") else tr("Screen") }) {
                if (it && !hasTorch) return@Segmented
                torch = it
                frequency = min(frequency, if (it) 25.0 else min(30.0, round(refresh / 4)))
            }
            if (!hasTorch) Caption(tr("No torch here: the screen flashes instead."))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Palette.orange)
                Spacer(Modifier.width(8.dp))
                Text(tr("Flashing lights can trigger seizures in people with photosensitive epilepsy."), color = Palette.orange, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (running && !torch) ScreenStrobe(frequency, duty) { running = false }
}

/** Full-screen flashing, timed from the display's frame clock, at full brightness. Tap to stop. */
@Composable
fun ScreenStrobe(frequency: Double, duty: Double, onStop: () -> Unit) {
    var nanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { nanos = it } }
    Dialog(onDismissRequest = onStop, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalContext.current.findActivity())?.window
        DisposableEffect(Unit) {
            val old = window?.attributes?.screenBrightness
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
            onDispose { window?.attributes = window?.attributes?.apply { screenBrightness = old ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
        val phase = (nanos / 1e9 * frequency) % 1.0
        Box(Modifier.fillMaxSize().background(if (phase < duty) Color.White else Color.Black).clickable(onClick = onStop), contentAlignment = Alignment.BottomCenter) {
            Text(tr("Tap to stop"), color = Color.Gray, modifier = Modifier.padding(bottom = 40.dp))
        }
    }
}
