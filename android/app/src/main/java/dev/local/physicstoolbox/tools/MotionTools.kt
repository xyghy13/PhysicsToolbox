package dev.local.physicstoolbox.tools

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.core.physics.Inclinometer
import dev.local.physicstoolbox.core.physics.Mechanics
import dev.local.physicstoolbox.core.signal.Vec3
import dev.local.physicstoolbox.core.signal.VectorLowPassFilter
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.MotionSample
import dev.local.physicstoolbox.sensors.MotionScenario
import dev.local.physicstoolbox.sensors.MotionService
import dev.local.physicstoolbox.ui.BigReadout
import dev.local.physicstoolbox.ui.ButtonRow
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.ChartSeries
import dev.local.physicstoolbox.ui.History
import dev.local.physicstoolbox.ui.LabeledSwitch
import dev.local.physicstoolbox.ui.LiveChart
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.RecordControls
import dev.local.physicstoolbox.ui.Recorder
import dev.local.physicstoolbox.ui.Segmented
import dev.local.physicstoolbox.ui.Stat
import dev.local.physicstoolbox.ui.StatGrid
import dev.local.physicstoolbox.ui.Throttle
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.WhileStarted
import dev.local.physicstoolbox.ui.degrees
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.radians
import dev.local.physicstoolbox.ui.signed
import dev.local.physicstoolbox.ui.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Collects motion samples while the screen is started. */
@Composable
fun CollectMotion(scenario: MotionScenario = MotionScenario.HANDHELD, receive: (MotionSample) -> Unit) {
    WhileStarted { MotionService.samples(scenario).collect { receive(it) } }
}

@Composable
fun HoldChip(hold: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(selected = hold, onClick = { onChange(!hold) }, label = { Text(tr("Hold")) }, leadingIcon = { Icon(Icons.Filled.Pause, null) })
}

/** A confirming tick when [trigger] becomes true. */
@Composable
fun HapticOnTrue(trigger: Boolean) {
    val view = LocalView.current
    LaunchedEffect(trigger) { if (trigger) view.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY) }
}

// Bubble level

class LevelModel {
    var gravity by mutableStateOf(Vec3(0.0, 0.0, -1.0))
        private set
    var hold by mutableStateOf(false)
    var flatZero by mutableStateOf(AppSettings.calibration("level.x", 0.0) to AppSettings.calibration("level.y", 0.0))
        private set
    var edgeZero by mutableDoubleStateOf(AppSettings.calibration("level.edge", 0.0))
        private set
    private val filter = VectorLowPassFilter(0.12, 0.01)
    private val throttle = Throttle(30.0)

    fun receive(s: MotionSample) {
        val g = filter(s.gravity)
        if (hold || !throttle.ready(s.time)) return
        gravity = g
    }

    val isFlat get() = Inclinometer.isFlat(gravity)
    val tilt: Pair<Double, Double>
        get() {
            val t = Inclinometer.flatTilt(gravity)
            return (t.first - flatZero.first) to (t.second - flatZero.second)
        }
    val edgeTilt get() = Inclinometer.wrap(Inclinometer.edgeTilt(gravity) - edgeZero)
    val mainAngle get() = if (isFlat) tilt.let { sqrt(it.first * it.first + it.second * it.second) } else edgeTilt
    val isLevel get() = abs(mainAngle) < 0.2

    fun zero() {
        if (isFlat) {
            val t = Inclinometer.flatTilt(gravity)
            flatZero = t
            AppSettings.setCalibration("level.x", t.first)
            AppSettings.setCalibration("level.y", t.second)
        } else {
            edgeZero = Inclinometer.edgeTilt(gravity)
            AppSettings.setCalibration("level.edge", edgeZero)
        }
    }

    fun resetZero() {
        flatZero = 0.0 to 0.0
        edgeZero = 0.0
        listOf("level.x", "level.y", "level.edge").forEach { AppSettings.setCalibration(it, null) }
    }
}

@Composable
fun LevelTool(onBack: () -> Unit) {
    val model = remember { LevelModel() }
    CollectMotion { model.receive(it) }
    HapticOnTrue(model.isLevel)
    ToolScaffold(ToolID.LEVEL, onBack) {
        Card {
            if (model.isFlat) {
                BubbleView(model.tilt.first, model.tilt.second, model.isLevel, Modifier.fillMaxWidth().height(300.dp))
            } else {
                VialView(model.edgeTilt, model.isLevel, Modifier.fillMaxWidth().padding(vertical = 90.dp).height(120.dp))
            }
        }
        Card {
            BigReadout(
                abs(model.mainAngle).fixed(1), "°",
                caption = if (model.isFlat) tr("Lying flat") else tr("Standing on an edge"),
                tint = if (model.isLevel) Palette.green else Color.Unspecified,
            )
            if (model.isFlat) {
                StatGrid(2, listOf(Stat(tr("Left–right"), model.tilt.first.signed(1), "°"), Stat(tr("Front–back"), model.tilt.second.signed(1), "°")))
            }
        }
        ButtonRow {
            Button(onClick = model::zero) {
                Icon(Icons.Filled.CenterFocusStrong, null)
                Text(" " + tr("Zero"))
            }
            OutlinedButton(onClick = model::resetZero) { Text(tr("Reset zero")) }
            HoldChip(model.hold) { model.hold = it }
        }
    }
}

/** Round bubble level: the bubble floats to the raised side. Full scale is ±10°. */
@Composable
fun BubbleView(x: Double, y: Double, level: Boolean, modifier: Modifier = Modifier) {
    val ax by animateFloatAsState(x.toFloat(), spring(stiffness = 600f), label = "x")
    val ay by animateFloatAsState(y.toFloat(), spring(stiffness = 600f), label = "y")
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val size = min(this.size.width, this.size.height)
        val radius = size / 2
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val bubble = size * 0.16f
        val scale = (radius - bubble / 2) / 10
        val r = sqrt(ax * ax + ay * ay)
        val clamp = if (r > 10) 10 / r else 1f
        drawCircle(Palette.green.copy(alpha = 0.12f), radius, c)
        drawCircle(outline.copy(alpha = 0.5f), radius, c, style = Stroke(2.dp.toPx()))
        listOf(2f, 5f).forEach { ring ->
            drawCircle(outline.copy(alpha = 0.3f), ring * scale + bubble / 2, c, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
        }
        drawLine(outline.copy(alpha = 0.3f), Offset(c.x, c.y - radius), Offset(c.x, c.y + radius))
        drawLine(outline.copy(alpha = 0.3f), Offset(c.x - radius, c.y), Offset(c.x + radius, c.y))
        drawCircle(ink.copy(alpha = 0.6f), bubble / 2 + 3.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
        val b = Offset(c.x + ax * clamp * scale, c.y - ay * clamp * scale)
        drawCircle(if (level) Palette.green else Palette.yellow, bubble / 2, b)
        drawCircle(Color.White.copy(alpha = 0.5f), bubble * 0.175f, b + Offset(-bubble * 0.15f, -bubble * 0.15f))
    }
}

/** Tube level for a phone standing on an edge. Full scale is ±10°. */
@Composable
fun VialView(angle: Double, level: Boolean, modifier: Modifier = Modifier) {
    val a by animateFloatAsState(angle.toFloat(), spring(stiffness = 600f), label = "angle")
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bubbleW = w * 0.2f
        val travel = (w - bubbleW) / 2
        drawRoundRect(Palette.green.copy(alpha = 0.12f), cornerRadius = CornerRadius(h / 2))
        drawRoundRect(outline.copy(alpha = 0.5f), cornerRadius = CornerRadius(h / 2), style = Stroke(2.dp.toPx()))
        val half = (bubbleW + 8.dp.toPx()) / 2
        drawLine(outline.copy(alpha = 0.5f), Offset(w / 2 - half, 0f), Offset(w / 2 - half, h), 2.dp.toPx())
        drawLine(outline.copy(alpha = 0.5f), Offset(w / 2 + half, 0f), Offset(w / 2 + half, h), 2.dp.toPx())
        val bh = h * 0.55f
        val cx = w / 2 - max(-10f, min(10f, a)) / 10 * travel
        drawRoundRect(
            if (level) Palette.green else Palette.yellow,
            topLeft = Offset(cx - bubbleW / 2, (h - bh) / 2), size = Size(bubbleW, bh), cornerRadius = CornerRadius(bh / 2),
        )
    }
}

// Protractor

class ProtractorModel {
    var gravity by mutableStateOf(Vec3(0.0, -1.0, 0.0))
        private set
    var reference by mutableStateOf<Vec3?>(null)
        private set
    var hold by mutableStateOf(false)
    private val filter = VectorLowPassFilter(0.15, 0.01)
    private val throttle = Throttle(30.0)

    fun receive(s: MotionSample) {
        val g = filter(s.gravity)
        if (hold || !throttle.ready(s.time)) return
        gravity = g
    }

    /** Angle of the screen from horizontal. */
    val inclination get() = Inclinometer.inclination(gravity)
    /** Rotation in the screen plane (phone upright = 0°). */
    val rotation get() = Inclinometer.screenRotation(gravity)

    /** Angle turned since Set Zero: in the screen plane when upright, in 3D otherwise. */
    val angleFromReference: Double?
        get() {
            val ref = reference ?: return null
            if (!Inclinometer.isFlat(gravity) && !Inclinometer.isFlat(ref)) return Inclinometer.wrap(rotation - Inclinometer.screenRotation(ref))
            return Inclinometer.angle(ref, gravity)
        }

    val dialAngle get() = angleFromReference ?: if (Inclinometer.isFlat(gravity)) inclination else rotation

    fun setZero() { reference = gravity }
    fun clearZero() { reference = null }
}

@Composable
fun ProtractorTool(onBack: () -> Unit) {
    val model = remember { ProtractorModel() }
    CollectMotion { model.receive(it) }
    ToolScaffold(ToolID.PROTRACTOR, onBack) {
        Card {
            ProtractorDial(model.dialAngle, Modifier.fillMaxWidth().height(200.dp))
            BigReadout(
                model.dialAngle.fixed(1), "°",
                caption = if (model.reference == null) tr("Angle from horizontal or upright") else tr("Angle turned since Set Zero"),
            )
        }
        Card {
            StatGrid(
                2,
                listOf(
                    Stat(tr("Screen from horizontal"), model.inclination.fixed(1), "°"),
                    Stat(tr("Rotation from upright"), model.rotation.signed(1), "°"),
                    Stat(tr("Complement"), (90 - abs(model.dialAngle)).fixed(1), "°"),
                    Stat(tr("Slope"), (tan(min(abs(model.inclination), 89.9).radians) * 100).fixed(1), "%"),
                ),
            )
        }
        ButtonRow {
            Button(onClick = model::setZero) {
                Icon(Icons.Filled.CenterFocusStrong, null)
                Text(" " + tr("Set Zero"))
            }
            if (model.reference != null) OutlinedButton(onClick = model::clearZero) { Text(tr("Clear")) }
            HoldChip(model.hold) { model.hold = it }
        }
    }
}

/** Half-circle protractor with a needle at [angle] degrees (0 = right, 90 = up; negative angles mirror). */
@Composable
fun ProtractorDial(angle: Double, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val style = TextStyle(fontSize = 10.sp, color = ink)
    Canvas(modifier) {
        val pad = 12.dp.toPx()
        val r = min(size.width / 2, size.height) - pad
        val c = Offset(size.width / 2, size.height - 4.dp.toPx())
        drawArc(ink, 180f, 180f, false, topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r), style = Stroke(2.dp.toPx()))
        for (d in 0..180 step 5) {
            val a = d.toDouble().radians
            val long = d % 30 == 0
            val inner = r - (if (long) 16 else if (d % 10 == 0) 10 else 6).dp.toPx()
            drawLine(
                ink, Offset(c.x + (cos(a) * inner).toFloat(), c.y - (sin(a) * inner).toFloat()),
                Offset(c.x + (cos(a) * r).toFloat(), c.y - (sin(a) * r).toFloat()), (if (long) 2 else 1).dp.toPx(),
            )
            if (long) {
                val l = measurer.measure("$d", style)
                val rr = r - 30.dp.toPx()
                drawText(l, topLeft = Offset(c.x + (cos(a) * rr).toFloat() - l.size.width / 2, c.y - (sin(a) * rr).toFloat() - l.size.height / 2))
            }
        }
        val shown = min(180.0, abs(angle))
        val a = shown.radians
        drawArc(Palette.orange.copy(alpha = 0.25f), 0f, -shown.toFloat(), true, topLeft = Offset(c.x - r * 0.35f, c.y - r * 0.35f), size = Size(r * 0.7f, r * 0.7f))
        drawLine(Palette.orange, c, Offset(c.x + (cos(a) * (r - 2)).toFloat(), c.y - (sin(a) * (r - 2)).toFloat()), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Palette.orange, 5.dp.toPx(), c)
    }
}

// G-force meter

class GForceModel {
    var includeGravity by mutableStateOf(true)
    var inG by mutableStateOf(true)
    var current by mutableStateOf(Vec3(0.0, 0.0, 1.0))
        private set
    var peak by mutableDoubleStateOf(0.0)
        private set
    var frame by mutableIntStateOf(0)
        private set
    val history = History(listOf("x", "y", "z", "|a|"), listOf(Palette.axisX, Palette.axisY, Palette.axisZ, Color.Gray))
    private val throttle = Throttle(25.0)
    private var start: Double? = null
    val recorder = Recorder("acceleration", listOf("x (g)", "y (g)", "z (g)", "total (g)"))

    fun receive(s: MotionSample) {
        val a = if (includeGravity) s.specificForce else s.linearAcceleration
        val m = a.length
        val t0 = start ?: s.time
        start = t0
        history.append(s.time - t0, a.x, a.y, a.z, m)
        recorder.append(s.time, a.x, a.y, a.z, m)
        if (m > peak) peak = m
        if (throttle.ready(s.time)) {
            current = a
            frame++
        }
    }

    fun resetPeak() { peak = 0.0 }

    val factor get() = if (inG) 1.0 else Mechanics.STANDARD_GRAVITY
    val unit get() = if (inG) "g" else "m/s²"
}

@Composable
fun GForceTool(onBack: () -> Unit) {
    val model = remember { GForceModel() }
    CollectMotion { model.receive(it) }
    val f = model.factor
    ToolScaffold(ToolID.G_FORCE, onBack) {
        Card {
            BigReadout(
                (model.current.length * f).fixed(if (model.inG) 3 else 2), model.unit,
                caption = if (model.includeGravity) tr("Total acceleration") else tr("Acceleration without gravity"),
            )
            StatGrid(
                4,
                listOf(
                    Stat("x", (model.current.x * f).signed(2), tint = Palette.axisX),
                    Stat("y", (model.current.y * f).signed(2), tint = Palette.axisY),
                    Stat("z", (model.current.z * f).signed(2), tint = Palette.axisZ),
                    Stat(tr("Peak"), (model.peak * f).fixed(2)),
                ),
            )
        }
        Card {
            model.frame
            LiveChart(scaled(model.history.series(), f), yLabel = model.unit, xDomain = model.history.xDomain)
        }
        Card {
            LabeledSwitch(tr("Include gravity"), model.includeGravity) { model.includeGravity = it }
            Segmented(listOf(true, false), model.inG, { if (it) "g" else "m/s²" }) { model.inG = it }
            OutlinedButton(onClick = model::resetPeak) { Text(tr("Reset peak")) }
            Text(tr("At rest the phone reads +1 g along the axis pointing up (Android's convention)."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Card { RecordControls(model.recorder) }
    }
}

fun scaled(series: List<ChartSeries>, factor: Double): List<ChartSeries> =
    if (factor == 1.0) series else series.map { s -> ChartSeries(s.name, s.color, s.xs, DoubleArray(s.ys.size) { s.ys[it] * factor }) }

// Gyroscope

class GyroscopeModel {
    var inDegrees by mutableStateOf(true)
    var rate by mutableStateOf(Vec3.ZERO)
        private set
    var attitude by mutableStateOf(Vec3.ZERO)
        private set
    var frame by mutableIntStateOf(0)
        private set
    val history = History(listOf("x", "y", "z"), listOf(Palette.axisX, Palette.axisY, Palette.axisZ))
    private val smoothed = VectorLowPassFilter(0.1, 0.01)
    private val throttle = Throttle(25.0)
    private var start: Double? = null
    val recorder = Recorder("rotation", listOf("x (rad/s)", "y (rad/s)", "z (rad/s)"))

    fun receive(s: MotionSample) {
        val t0 = start ?: s.time
        start = t0
        val r = smoothed(s.rotationRate)
        history.append(s.time - t0, s.rotationRate.x, s.rotationRate.y, s.rotationRate.z)
        recorder.append(s.time, s.rotationRate.x, s.rotationRate.y, s.rotationRate.z)
        if (throttle.ready(s.time)) {
            rate = r
            attitude = s.attitude
            frame++
        }
    }

    val rpm get() = Mechanics.rpm(rate.length)
    fun display(radPerSecond: Double) = if (inDegrees) radPerSecond.degrees else radPerSecond
    val unit get() = if (inDegrees) "°/s" else "rad/s"
}

@Composable
fun GyroscopeTool(onBack: () -> Unit) {
    val model = remember { GyroscopeModel() }
    CollectMotion(MotionScenario.SPIN) { model.receive(it) }
    ToolScaffold(ToolID.GYROSCOPE, onBack) {
        Card {
            BigReadout(model.rpm.fixed(1), "rpm", caption = tr("Rotation speed"))
            StatGrid(
                4,
                listOf(
                    Stat("x", model.display(model.rate.x).signed(1), tint = Palette.axisX),
                    Stat("y", model.display(model.rate.y).signed(1), tint = Palette.axisY),
                    Stat("z", model.display(model.rate.z).signed(1), tint = Palette.axisZ),
                    Stat(tr("Total"), model.display(model.rate.length).fixed(1)),
                ),
            )
            Text(model.unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Card {
            model.frame
            LiveChart(scaled(model.history.series(), if (model.inDegrees) 180 / PI else 1.0), yLabel = model.unit, xDomain = model.history.xDomain)
        }
        Card(tr("Attitude")) {
            StatGrid(
                3,
                listOf(
                    Stat(tr("Roll"), model.attitude.x.degrees.signed(1), "°"),
                    Stat(tr("Pitch"), model.attitude.y.degrees.signed(1), "°"),
                    Stat(tr("Yaw"), model.attitude.z.degrees.signed(1), "°"),
                ),
            )
        }
        Card { Segmented(listOf(true, false), model.inDegrees, { if (it) "°/s" else "rad/s" }) { model.inDegrees = it } }
        Card { RecordControls(model.recorder) }
    }
}
