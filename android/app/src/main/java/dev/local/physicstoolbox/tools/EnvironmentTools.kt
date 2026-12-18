package dev.local.physicstoolbox.tools

import android.Manifest
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.core.physics.Barometric
import dev.local.physicstoolbox.core.physics.Inclinometer
import dev.local.physicstoolbox.core.signal.AngleLowPassFilter
import dev.local.physicstoolbox.core.signal.VectorLowPassFilter
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.HeadingReading
import dev.local.physicstoolbox.sensors.LocationReading
import dev.local.physicstoolbox.sensors.LocationService
import dev.local.physicstoolbox.sensors.MotionSample
import dev.local.physicstoolbox.sensors.PressureSample
import dev.local.physicstoolbox.sensors.PressureService
import dev.local.physicstoolbox.sensors.SatelliteStatus
import dev.local.physicstoolbox.sensors.ToneEngine
import dev.local.physicstoolbox.ui.BigReadout
import dev.local.physicstoolbox.ui.ButtonRow
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.Cardinal
import dev.local.physicstoolbox.ui.ChartSeries
import dev.local.physicstoolbox.ui.History
import dev.local.physicstoolbox.ui.LabeledSwitch
import dev.local.physicstoolbox.ui.LiveChart
import dev.local.physicstoolbox.ui.Notice
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.RecordControls
import dev.local.physicstoolbox.ui.Recorder
import dev.local.physicstoolbox.ui.RequirePermissions
import dev.local.physicstoolbox.ui.Segmented
import dev.local.physicstoolbox.ui.Stat
import dev.local.physicstoolbox.ui.StatGrid
import dev.local.physicstoolbox.ui.Stepper
import dev.local.physicstoolbox.ui.Throttle
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.WhileStarted
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.fixedOrDash
import dev.local.physicstoolbox.ui.radians
import dev.local.physicstoolbox.ui.signed
import dev.local.physicstoolbox.ui.tr
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val locationPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Offers location access without blocking the tool (true north, sea-level altitude). */
@Composable
private fun LocationHint(message: String) {
    if (AppEnvironment.isSimulated) return
    val context = LocalContext.current
    var granted by remember { mutableStateOf(locationPermissions.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> granted = r.values.any { it } }
    if (!granted) {
        Notice(message, warning = false) {
            OutlinedButton(onClick = { launcher.launch(locationPermissions.toTypedArray()) }) { Text(tr("Allow location")) }
        }
    }
}

// Compass

class CompassModel {
    var useTrueNorth by mutableStateOf(true)
    var hold by mutableStateOf(false)
    var reading by mutableStateOf<HeadingReading?>(null)
        private set
    var smoothed by mutableDoubleStateOf(0.0)
        private set
    private val smoothing = AngleLowPassFilter(0.15, 0.05)

    fun receive(r: HeadingReading) {
        if (hold) return
        reading = r
        smoothed = smoothing(if (useTrueNorth) r.trueHeading ?: r.magnetic else r.magnetic)
    }

    val trueNorthAvailable get() = reading?.trueHeading != null
    val declination: Double? get() = reading?.let { r -> r.trueHeading?.let { Inclinometer.wrap(it - r.magnetic) } }
}

@Composable
fun CompassTool(onBack: () -> Unit) {
    val model = remember { CompassModel() }
    WhileStarted { LocationService.headings().collect { model.receive(it) } }
    ToolScaffold(ToolID.COMPASS, onBack) {
        Card {
            CompassDial(model.smoothed, Modifier.fillMaxWidth().height(300.dp))
            BigReadout(model.smoothed.fixed(0), "°")
            Text(
                Cardinal.name(model.smoothed), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Palette.red,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        Card {
            val r = model.reading
            val poor = r == null || r.accuracy < 1
            StatGrid(
                2,
                listOf(
                    Stat(tr("Magnetic heading"), r?.magnetic.fixedOrDash(1), "°"),
                    Stat(tr("True heading"), r?.trueHeading.fixedOrDash(1), "°"),
                    Stat(tr("Declination"), model.declination?.signed(1) ?: "—", "°"),
                    Stat(tr("Accuracy"), accuracyName(r?.accuracy), tint = if (poor) Palette.orange else Color.Unspecified),
                ),
            )
            if (r != null && poor) Text(tr("Move the phone in a figure of eight to calibrate the compass."), color = Palette.orange, style = MaterialTheme.typography.bodySmall)
        }
        Card {
            Segmented(listOf(true, false), model.useTrueNorth, { if (it) tr("True north") else tr("Magnetic north") }) { model.useTrueNorth = it }
            if (model.useTrueNorth && !model.trueNorthAvailable) Caption(tr("True north needs your location. Magnetic north is shown until it's known."))
            LabeledSwitch(tr("Hold"), model.hold) { model.hold = it }
            Caption(tr("Lying flat, the top edge points to the heading; held upright, the back camera does."))
        }
        LocationHint(tr("Location access is off, so only magnetic north is available."))
    }
}

fun accuracyName(a: Int?): String = when (a) {
    null -> "—"
    2 -> tr("High")
    1 -> tr("Medium")
    0 -> tr("Low")
    else -> tr("Unreliable")
}

/** Compass card that turns so north points to north; the lubber line is at the top. */
@Composable
fun CompassDial(heading: Double, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    val cardinals = listOf(Cardinal.name(0.0), Cardinal.name(90.0), Cardinal.name(180.0), Cardinal.name(270.0))
    Canvas(modifier) {
        val r = min(size.width, size.height) / 2 - 8.dp.toPx()
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(ink, r, c, style = Stroke(2.dp.toPx()))
        for (d in 0 until 360 step 5) {
            val a = (d - heading - 90).radians
            val long = d % 30 == 0
            val inner = r - (if (long) 16 else if (d % 10 == 0) 10 else 5).dp.toPx()
            drawLine(
                if (d == 0) Palette.red else ink,
                Offset(c.x + (cos(a) * inner).toFloat(), c.y + (sin(a) * inner).toFloat()),
                Offset(c.x + (cos(a) * r).toFloat(), c.y + (sin(a) * r).toFloat()),
                (if (long) 2 else 1).dp.toPx(),
            )
            if (long) {
                val text = if (d % 90 == 0) cardinals[d / 90] else "$d"
                val style = if (d % 90 == 0) TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (d == 0) Palette.red else strong) else TextStyle(fontSize = 12.sp, color = ink)
                val l = measurer.measure(text, style)
                val rr = r - 32.dp.toPx()
                drawText(l, topLeft = Offset(c.x + (cos(a) * rr).toFloat() - l.size.width / 2, c.y + (sin(a) * rr).toFloat() - l.size.height / 2))
            }
        }
        drawLine(Palette.orange, Offset(c.x, c.y - r - 6.dp.toPx()), Offset(c.x, c.y - r + 22.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
        val k = 14.dp.toPx()
        drawLine(ink, Offset(c.x - k, c.y), Offset(c.x + k, c.y), 1.dp.toPx())
        drawLine(ink, Offset(c.x, c.y - k), Offset(c.x, c.y + k), 1.dp.toPx())
    }
}

// Magnetometer

class MagnetometerModel(private val tone: ToneEngine) {
    var field by mutableStateOf(dev.local.physicstoolbox.core.signal.Vec3.ZERO)
        private set
    var accuracy by mutableIntStateOf(-1)
        private set
    var baseline by mutableStateOf<Double?>(null)
        private set
    var peak by mutableDoubleStateOf(0.0)
        private set
    var frame by mutableIntStateOf(0)
        private set
    var sound by mutableStateOf(false)
        private set
    val history = History(listOf("x", "y", "z", "|B|"), listOf(Palette.axisX, Palette.axisY, Palette.axisZ, Color.Gray))
    private val filter = VectorLowPassFilter(0.08, 0.01)
    private val throttle = Throttle(25.0)
    private var start: Double? = null
    val recorder = Recorder("magnetic-field", listOf("x (µT)", "y (µT)", "z (µT)", "total (µT)"))

    fun toggleSound(on: Boolean) {
        sound = on
        if (!on) tone.stop()
    }

    fun receive(s: MotionSample) {
        val b = filter(s.magneticField)
        val total = b.length
        val t0 = start ?: s.time
        start = t0
        history.append(s.time - t0, b.x, b.y, b.z, total)
        recorder.append(s.time, b.x, b.y, b.z, total)
        if (total > peak) peak = total
        if (!throttle.ready(s.time)) return
        field = b
        accuracy = s.magneticAccuracy
        frame++
        if (sound) {
            // Pitch rises with the change from the zero point: 300 Hz + 15 Hz per µT.
            val change = abs(total - (baseline ?: total))
            tone.amplitude = 0.25
            tone.frequency = min(300 + 15 * change, 3000.0)
            if (!tone.isPlaying) tone.play()
        }
    }

    val total get() = field.length
    val change: Double? get() = baseline?.let { total - it }

    fun zero() {
        baseline = total
        peak = total
    }
}

@Composable
fun MagnetometerTool(onBack: () -> Unit) {
    val tone = remember { ToneEngine() }
    DisposableEffect(Unit) { onDispose { tone.release() } }
    val model = remember { MagnetometerModel(tone) }
    WhileStarted {
        try {
            dev.local.physicstoolbox.sensors.MotionService.samples().collect { model.receive(it) }
        } finally {
            tone.stop()
        }
    }
    ToolScaffold(ToolID.MAGNETOMETER, onBack) {
        Card {
            BigReadout(model.total.fixed(1), "µT", caption = tr("Total field"))
            StatGrid(
                4,
                listOf(
                    Stat("x", model.field.x.signed(1), tint = Palette.axisX),
                    Stat("y", model.field.y.signed(1), tint = Palette.axisY),
                    Stat("z", model.field.z.signed(1), tint = Palette.axisZ),
                    Stat(tr("Peak"), model.peak.fixed(0)),
                ),
            )
        }
        model.change?.let { change ->
            Card(tr("Metal finder")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    dev.local.physicstoolbox.ui.StatReadout(tr("Change from zero"), change.signed(1), "µT", tint = if (abs(change) > 10) Palette.red else Color.Unspecified)
                    Spacer(Modifier.width(12.dp))
                    val level = (min(abs(change), 100.0) / 100).toFloat()
                    LinearProgressIndicator(
                        progress = { level }, modifier = Modifier.weight(1f).height(8.dp),
                        color = if (level < 0.3f) Palette.green else if (level < 0.7f) Palette.yellow else Palette.red,
                    )
                }
            }
        }
        Card {
            model.frame
            LiveChart(model.history.series(), yLabel = "µT", xDomain = model.history.xDomain)
        }
        Card {
            ButtonRow {
                Button(onClick = model::zero) {
                    Icon(Icons.Filled.CenterFocusStrong, null)
                    Text(" " + tr("Zero"))
                }
                FilterChip(model.sound, onClick = { model.toggleSound(!model.sound) }, label = { Text(tr("Sound")) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) })
            }
            Caption(if (model.accuracy < 0) tr("Uncalibrated: move the phone in a figure of eight.") else tr("Calibrated field."))
        }
        Card { RecordControls(model.recorder) }
    }
}

// Barometer

enum class PressureUnit(val symbol: String, val digits: Int) {
    HPA("hPa", 2), KPA("kPa", 3), MMHG("mmHg", 2), INHG("inHg", 3);

    fun convert(hPa: Double) = when (this) {
        HPA -> hPa
        KPA -> hPa / 10
        MMHG -> hPa * 0.750_062
        INHG -> hPa * 0.029_530
    }
}

class BarometerModel {
    var unit by mutableStateOf(PressureUnit.HPA)
    var latest by mutableStateOf<PressureSample?>(null)
        private set
    val times = mutableStateListOf<Double>()
    val pressures = mutableStateListOf<Double>()
    private var start: Double? = null
    val recorder = Recorder("pressure", listOf("pressure (hPa)"))

    fun receive(s: PressureSample) {
        val t0 = start ?: s.time
        start = t0
        latest = s
        times.add(s.time - t0)
        pressures.add(s.pressure)
        recorder.append(s.time, s.pressure)
    }

    val tendency: Double? get() = Barometric.tendency(times.toDoubleArray(), pressures.toDoubleArray())

    val seaLevelPressure: Double?
        get() {
            val s = latest ?: return null
            val altitude = s.gpsAltitude ?: return null
            return Barometric.seaLevelPressure(s.pressure, altitude)
        }

    fun series() = listOf(ChartSeries("p", Palette.teal, times.toDoubleArray(), DoubleArray(pressures.size) { unit.convert(pressures[it]) }))
}

@Composable
fun BarometerTool(onBack: () -> Unit) {
    val model = remember { BarometerModel() }
    WhileStarted { PressureService.samples().collect { model.receive(it) } }
    ToolScaffold(ToolID.BAROMETER, onBack) {
        val s = model.latest
        if (s != null) {
            Card {
                BigReadout(model.unit.convert(s.pressure).fixed(model.unit.digits), model.unit.symbol, caption = tr("Air pressure"))
                StatGrid(
                    2,
                    listOf(
                        Stat(tr("Trend per 3 h"), model.tendency?.signed(2) ?: "—", "hPa"),
                        Stat(tr("Sea-level pressure"), model.seaLevelPressure.fixedOrDash(1), "hPa"),
                        Stat(tr("Pressure altitude"), Barometric.altitude(s.pressure).fixed(0), "m"),
                        Stat(tr("Boiling point of water"), Barometric.boilingPoint(s.pressure).fixed(1), "°C"),
                    ),
                )
                val t = model.tendency
                if (t != null) {
                    val (label, icon, color) = when {
                        t < -1 -> Triple(tr("Falling: weather may get worse"), Icons.AutoMirrored.Filled.TrendingDown, Palette.orange)
                        t > 1 -> Triple(tr("Rising: weather may improve"), Icons.AutoMirrored.Filled.TrendingUp, Palette.green)
                        else -> Triple(tr("Steady"), Icons.AutoMirrored.Filled.TrendingFlat, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = color)
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = color, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Caption(tr("The trend appears after a minute of readings."))
                }
            }
            Card { LiveChart(model.series(), yLabel = model.unit.symbol, fitSpan = model.unit.convert(1.0)) }
        } else {
            Card { Waiting(tr("Waiting for the barometer…")) }
        }
        Card { Segmented(PressureUnit.entries, model.unit, { it.symbol }) { model.unit = it } }
        LocationHint(tr("Allow location to work out sea-level pressure from the GPS altitude."))
        Card { RecordControls(model.recorder) }
    }
}

@Composable
fun Waiting(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text)
    }
}

// Altimeter

class AltimeterModel {
    var floorHeight by mutableDoubleStateOf(3.0)
    var latest by mutableStateOf<PressureSample?>(null)
        private set
    /** Pressure at the zero point, hPa. */
    private var zeroPressure: Double? = null
    val times = mutableStateListOf<Double>()
    val heights = mutableStateListOf<Double>()
    var highest by mutableDoubleStateOf(Double.NEGATIVE_INFINITY)
        private set
    var lowest by mutableDoubleStateOf(Double.POSITIVE_INFINITY)
        private set
    private var start: Double? = null
    val recorder = Recorder("altitude", listOf("height change (m)", "pressure (hPa)"))

    /** Height change from pressure, by the barometric formula around the zero point. */
    private fun heightOf(p: Double): Double {
        val p0 = zeroPressure ?: p
        return Barometric.altitude(p) - Barometric.altitude(p0)
    }

    fun receive(s: PressureSample) {
        if (zeroPressure == null) zeroPressure = s.pressure
        val t0 = start ?: s.time
        start = t0
        latest = s
        val h = heightOf(s.pressure)
        times.add(s.time - t0)
        heights.add(h)
        highest = max(highest, h)
        lowest = min(lowest, h)
        recorder.append(s.time, h, s.pressure)
    }

    val height get() = latest?.let { heightOf(it.pressure) } ?: 0.0
    val floors get() = Barometric.floors(height, floorHeight)

    fun reset() {
        zeroPressure = latest?.pressure
        times.clear()
        heights.clear()
        highest = 0.0
        lowest = 0.0
    }
}

@Composable
fun AltimeterTool(onBack: () -> Unit) {
    val model = remember { AltimeterModel() }
    WhileStarted { PressureService.samples().collect { model.receive(it) } }
    ToolScaffold(ToolID.ALTIMETER, onBack) {
        Card {
            BigReadout(model.height.signed(2), "m", caption = tr("Height change since reset"))
            val s = model.latest
            StatGrid(
                2,
                listOf(
                    Stat(tr("Floors"), model.floors.let { if (it > 0) "+$it" else "$it" }),
                    Stat(tr("Above sea level"), s?.gpsAltitude.fixedOrDash(0), s?.gpsAccuracy?.let { "m ±" + it.fixed(0) } ?: "m"),
                    Stat(tr("Highest"), if (model.highest.isFinite()) model.highest.signed(2) else "—", "m"),
                    Stat(tr("Lowest"), if (model.lowest.isFinite()) model.lowest.signed(2) else "—", "m"),
                ),
            )
        }
        Card { LiveChart(listOf(ChartSeries("h", Palette.teal, model.times.toDoubleArray(), model.heights.toDoubleArray())), yLabel = "m", fitSpan = 1.0) }
        Card {
            Stepper(
                tr("Floor height"), "${model.floorHeight.fixed(1)} m",
                onMinus = { model.floorHeight = max(2.0, model.floorHeight - 0.1) },
                onPlus = { model.floorHeight = min(6.0, model.floorHeight + 0.1) },
            )
            Button(onClick = model::reset) {
                Icon(Icons.Filled.Refresh, null)
                Text(" " + tr("Reset"))
            }
        }
        LocationHint(tr("Allow location to show the height above sea level from GPS."))
        Card { RecordControls(model.recorder) }
    }
}

// GPS speedometer

enum class SpeedUnit(val symbol: String, val factor: Double) {
    KMH("km/h", 3.6), MS("m/s", 1.0), MPH("mph", 2.236_936), KNOTS("kn", 1.943_844)
}

class GPSModel {
    var unit by mutableStateOf(SpeedUnit.KMH)
    var latest by mutableStateOf<LocationReading?>(null)
        private set
    var satellites by mutableStateOf<SatelliteStatus?>(null)
    var distance by mutableDoubleStateOf(0.0)
        private set
    var maxSpeed by mutableDoubleStateOf(0.0)
        private set
    val times = mutableStateListOf<Double>()
    val speeds = mutableStateListOf<Double>()
    private var lastGood: LocationReading? = null
    private var start: Long? = null
    val recorder = Recorder("gps", listOf("latitude", "longitude", "altitude (m)", "speed (m/s)", "course (°)", "accuracy (m)"))

    fun receive(r: LocationReading) {
        latest = r
        val t0 = start ?: r.timeMillis
        start = t0
        val t = (r.timeMillis - t0) / 1000.0
        r.speed?.let {
            maxSpeed = max(maxSpeed, it)
            times.add(t)
            speeds.add(it)
        }
        // Add to the distance only with a good fix, and ignore jitter while standing still.
        if (r.horizontalAccuracy < 20) {
            val last = lastGood
            if (last != null) {
                val out = FloatArray(1)
                Location.distanceBetween(last.latitude, last.longitude, r.latitude, r.longitude, out)
                val step = out[0].toDouble()
                if (step > max(r.horizontalAccuracy * 0.5, 2.0)) {
                    distance += step
                    lastGood = r
                }
            } else {
                lastGood = r
            }
        }
        recorder.append(r.timeMillis / 1000.0, r.latitude, r.longitude, r.altitude ?: Double.NaN, r.speed ?: Double.NaN, r.course ?: Double.NaN, r.horizontalAccuracy)
    }

    val averageSpeed: Double?
        get() {
            val s = start ?: return null
            val l = latest ?: return null
            val elapsed = (l.timeMillis - s) / 1000.0
            return if (elapsed > 5) distance / elapsed else null
        }

    fun reset() {
        distance = 0.0
        maxSpeed = 0.0
        times.clear()
        speeds.clear()
        lastGood = null
        start = null
    }
}

@Composable
fun GPSTool(onBack: () -> Unit) {
    val model = remember { GPSModel() }
    ToolScaffold(ToolID.GPS, onBack) {
        RequirePermissions(locationPermissions, tr("Location access is off. Allow it to measure speed and position.")) {
            WhileStarted { LocationService.locations().collect { model.receive(it) } }
            WhileStarted { LocationService.satellites().collect { model.satellites = it } }
            GPSContent(model)
        }
    }
}

@Composable
private fun GPSContent(model: GPSModel) {
    androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
        if (!AppEnvironment.isSimulated && !LocationService.isGpsEnabled) {
            Notice(tr("Location is turned off in the phone's settings. Turn it on to get a GPS fix."))
        }
        val r = model.latest
        val f = model.unit.factor
        if (r != null) {
            Card {
                BigReadout(r.speed?.let { (it * f).fixed(1) } ?: "—", model.unit.symbol, caption = tr("Speed"))
                StatGrid(
                    3,
                    listOf(
                        Stat(tr("Course"), r.course?.let { it.fixed(0) + "°" } ?: "—"),
                        Stat(tr("Max"), (model.maxSpeed * f).fixed(1)),
                        Stat(tr("Average"), model.averageSpeed?.let { (it * f).fixed(1) } ?: "—"),
                        Stat(tr("Distance"), if (model.distance >= 1000) (model.distance / 1000).fixed(2) else model.distance.fixed(0), if (model.distance >= 1000) "km" else "m"),
                        Stat(tr("Altitude"), r.altitude.fixedOrDash(0), "m"),
                        Stat(tr("Accuracy"), "±" + r.horizontalAccuracy.fixed(0), "m", tint = if (r.horizontalAccuracy > 20) Palette.orange else Color.Unspecified),
                    ),
                )
            }
            Card(tr("Position")) {
                SelectionContainer { Text("${r.latitude.fixed(6)}, ${r.longitude.fixed(6)}", fontFamily = FontFamily.Monospace) }
            }
            Card {
                LiveChart(listOf(ChartSeries("v", Palette.teal, model.times.toDoubleArray(), DoubleArray(model.speeds.size) { model.speeds[it] * f })), yLabel = model.unit.symbol)
            }
        } else {
            Card { Waiting(tr("Waiting for a GPS fix…")) }
        }
        model.satellites?.let { s ->
            Card(tr("Satellites")) {
                StatGrid(
                    3,
                    listOf(
                        Stat(tr("In view"), "${s.inView}"),
                        Stat(tr("Used in fix"), "${s.used}"),
                        Stat(tr("Second frequency"), "${s.dualFrequency}"),
                    ),
                )
                Caption(s.constellations.sorted().joinToString(" · ") { constellationName(it) })
            }
        }
        Card {
            Segmented(SpeedUnit.entries, model.unit, { it.symbol }) { model.unit = it }
            OutlinedButton(onClick = model::reset) {
                Icon(Icons.Filled.Refresh, null)
                Text(" " + tr("Reset trip"))
            }
        }
        Card { RecordControls(model.recorder) }
    }
}

private fun constellationName(type: Int) = when (type) {
    GnssStatus.CONSTELLATION_GPS -> "GPS"
    GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
    GnssStatus.CONSTELLATION_BEIDOU -> tr("BeiDou")
    GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
    GnssStatus.CONSTELLATION_QZSS -> "QZSS"
    GnssStatus.CONSTELLATION_IRNSS -> "NavIC"
    GnssStatus.CONSTELLATION_SBAS -> "SBAS"
    else -> "?"
}
