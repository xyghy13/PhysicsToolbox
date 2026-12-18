package dev.local.physicstoolbox.tools

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.core.dsp.SpectrumAnalyzer
import dev.local.physicstoolbox.core.physics.FreeFallDetector
import dev.local.physicstoolbox.core.physics.Mechanics
import dev.local.physicstoolbox.core.physics.SlideDetector
import dev.local.physicstoolbox.core.signal.DoubleRing
import dev.local.physicstoolbox.core.signal.LowPassFilter
import dev.local.physicstoolbox.core.signal.PeriodEstimate
import dev.local.physicstoolbox.core.signal.PeriodEstimator
import dev.local.physicstoolbox.core.signal.Statistics
import dev.local.physicstoolbox.core.signal.UniformResampler
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.MotionSample
import dev.local.physicstoolbox.sensors.MotionScenario
import dev.local.physicstoolbox.sensors.MotionService
import dev.local.physicstoolbox.ui.BigReadout
import dev.local.physicstoolbox.ui.Caption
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
import dev.local.physicstoolbox.ui.Stepper
import dev.local.physicstoolbox.ui.Throttle
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.WhileStarted
import dev.local.physicstoolbox.ui.degrees
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.fixedOrDash
import dev.local.physicstoolbox.ui.signed
import dev.local.physicstoolbox.ui.tr
import dev.local.physicstoolbox.ui.trf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tan

/** Shared analysis for the pendulum and spring labs: the last seconds of a signal on a 100 Hz grid, and its period. */
class OscillationAnalysis(var window: Double = 20.0) {
    val rate = MotionService.RATE
    private val signal = DoubleRing(3000)
    private val resampler = UniformResampler(rate)
    var estimate by mutableStateOf<PeriodEstimate?>(null)
        private set
    /** Amplitude of the signal (peak), from its RMS over the last few periods. */
    var amplitude by mutableDoubleStateOf(0.0)
        private set

    /** Sensor events come at roughly 100 Hz; the estimators need an exact grid. */
    fun append(time: Double, value: Double) = resampler.add(time, value).forEach { signal.append(it) }

    fun analyse(minPeriod: Double, maxPeriod: Double) {
        val dt = 1 / rate
        val x = signal.suffix((window / dt).toInt())
        if (x.size <= (2 * minPeriod / dt).toInt()) {
            estimate = null
            return
        }
        var e = PeriodEstimator.zeroCrossings(x, dt)
        if (e == null || e.jitter > 0.1 || e.period < minPeriod || e.period > maxPeriod) {
            e = PeriodEstimator.autocorrelation(x, dt, minPeriod, maxPeriod)
        }
        estimate = e
        if (e != null) {
            val recent = x.copyOfRange(max(0, x.size - (2 * e.period / dt).toInt()), x.size)
            val m = Statistics.mean(recent)
            amplitude = Statistics.rms(DoubleArray(recent.size) { recent[it] - m }) * sqrt(2.0)
        }
    }

    fun reset() {
        signal.clear()
        resampler.reset()
        estimate = null
        amplitude = 0.0
    }
}

// Pendulum

class PendulumModel {
    var length by mutableDoubleStateOf(1.0)
    var correctAmplitude by mutableStateOf(true)
    val analysis = OscillationAnalysis()
    val history = History(listOf("ω"), listOf(Palette.green), window = 10.0)
    var frame by mutableIntStateOf(0)
        private set
    private val axisBuffers = List(3) { DoubleRing(2000) }
    private val throttle = Throttle(20.0)
    private val analysisThrottle = Throttle(2.0)
    private var start: Double? = null
    private var axis = 2
    private var count = 0
    val recorder = Recorder("pendulum", listOf("ωx (rad/s)", "ωy (rad/s)", "ωz (rad/s)"))

    fun receive(s: MotionSample) {
        val t0 = start ?: s.time
        start = t0
        val r = s.rotationRate
        for (i in 0..2) axisBuffers[i].append(r[i])
        // Follow the axis that swings the most.
        if (++count % 100 == 0) {
            val sd = axisBuffers.map { Statistics.standardDeviation(it.toArray()) }
            axis = sd.indices.maxBy { sd[it] }
        }
        analysis.append(s.time, r[axis])
        history.append(s.time - t0, r[axis].degrees)
        recorder.append(s.time, r.x, r.y, r.z)
        if (analysisThrottle.ready(s.time)) analysis.analyse(0.3, 6.0)
        if (throttle.ready(s.time)) frame++
    }

    val period get() = analysis.estimate?.period

    /** Swing amplitude in radians: angular velocity amplitude Ω = θ₀·2π/T. */
    val amplitude: Double? get() = period?.let { analysis.amplitude * it / (2 * PI) }

    val gravity: Double? get() = period?.let { Mechanics.pendulumGravity(length, it, if (correctAmplitude) amplitude ?: 0.0 else 0.0) }

    /** Uncertainty of g from the spread of the cycle lengths. */
    val gravityUncertainty: Double?
        get() {
            val e = analysis.estimate ?: return null
            val g = gravity ?: return null
            return if (e.cycles > 1) g * 2 * e.jitter / sqrt(e.cycles.toDouble()) else null
        }

    fun reset() {
        analysis.reset()
        history.clear()
        axisBuffers.forEach { it.clear() }
        frame++
    }
}

@Composable
fun PendulumLab(onBack: () -> Unit) {
    val model = remember { PendulumModel() }
    CollectMotion(MotionScenario.PENDULUM) { model.receive(it) }
    ToolScaffold(ToolID.PENDULUM, onBack) {
        Card {
            BigReadout(model.gravity.fixedOrDash(3), "m/s²", caption = tr("Gravitational acceleration g"))
            model.gravityUncertainty?.let { Caption("± ${it.fixed(3)} m/s²") }
            StatGrid(
                3,
                listOf(
                    Stat(tr("Period"), model.period.fixedOrDash(3), "s"),
                    Stat(tr("Cycles"), model.analysis.estimate?.cycles?.toString() ?: "—"),
                    Stat(tr("Amplitude"), model.amplitude?.degrees.fixedOrDash(1), "°", tint = if ((model.amplitude ?: 0.0).degrees > 15) Palette.orange else Color.Unspecified),
                ),
            )
        }
        Card(tr("Angular velocity")) {
            model.frame
            LiveChart(model.history.series(), yLabel = "°/s", xDomain = model.history.xDomain)
        }
        Card(tr("Pendulum")) {
            Stepper(
                tr("Length to the phone's centre"), "${model.length.fixed(2)} m",
                { model.length = max(0.1, round((model.length - 0.01) * 100) / 100) }, { model.length = min(5.0, round((model.length + 0.01) * 100) / 100) },
            )
            Row {
                listOf(0.5, 1.0, 1.5, 2.0).forEach { l ->
                    TextButton(onClick = { model.length = l }) { Text("${l.fixed(1)} m") }
                }
            }
            LabeledSwitch(tr("Correct for swing amplitude"), model.correctAmplitude) { model.correctAmplitude = it }
            Caption(trf("Theory: T = 2π√(L/g). For L = %s m and g = 9.81 m/s², T = %s s.", model.length.fixed(2), Mechanics.pendulumPeriod(model.length).fixed(3)))
            OutlinedButton(onClick = model::reset) {
                Icon(Icons.Filled.Refresh, null)
                Text(" " + tr("Reset"))
            }
        }
        Card { RecordControls(model.recorder) }
    }
}

// Spring

class SpringModel {
    var extraMass by mutableDoubleStateOf(0.0) // grams
    val analysis = OscillationAnalysis(15.0)
    val history = History(listOf("a"), listOf(Palette.green), window = 10.0)
    var frame by mutableIntStateOf(0)
        private set
    private val throttle = Throttle(20.0)
    private val analysisThrottle = Throttle(2.0)
    private var start: Double? = null
    val recorder = Recorder("spring", listOf("vertical acceleration (m/s²)"))

    fun receive(s: MotionSample) {
        val t0 = start ?: s.time
        start = t0
        val g = s.gravity
        val n = g.length
        if (n <= 0) return
        // Acceleration along gravity (down), m/s².
        val a = s.linearAcceleration.dot(g) / n * Mechanics.STANDARD_GRAVITY
        analysis.append(s.time, a)
        history.append(s.time - t0, a)
        recorder.append(s.time, a)
        if (analysisThrottle.ready(s.time)) analysis.analyse(0.15, 5.0)
        if (throttle.ready(s.time)) frame++
    }

    val mass get() = AppSettings.phoneMass + extraMass / 1000
    val period get() = analysis.estimate?.period
    val springConstant get() = period?.let { Mechanics.springConstant(mass, it) }

    /** Displacement amplitude from the acceleration amplitude: x = a/ω². */
    val displacement: Double? get() = period?.let { val w = 2 * PI / it; analysis.amplitude / (w * w) }

    fun reset() {
        analysis.reset()
        history.clear()
        frame++
    }
}

@Composable
fun SpringLab(onBack: () -> Unit) {
    val model = remember { SpringModel() }
    CollectMotion(MotionScenario.SPRING) { model.receive(it) }
    ToolScaffold(ToolID.SPRING, onBack) {
        Card {
            BigReadout(model.springConstant.fixedOrDash(2), "N/m", caption = tr("Spring constant k"))
            StatGrid(
                3,
                listOf(
                    Stat(tr("Period"), model.period.fixedOrDash(3), "s"),
                    Stat(tr("Frequency"), model.period?.let { (1 / it).fixed(2) } ?: "—", "Hz"),
                    Stat(tr("Amplitude"), model.displacement?.let { (it * 100).fixed(1) } ?: "—", "cm"),
                ),
            )
        }
        Card(tr("Vertical acceleration")) {
            model.frame
            LiveChart(model.history.series(), yLabel = "m/s²", xDomain = model.history.xDomain)
        }
        Card(tr("Mass")) {
            Row(Modifier.fillMaxWidth()) {
                Text(tr("Phone (set in Settings)"), Modifier.weight(1f))
                Text("${(AppSettings.phoneMass * 1000).fixed(0)} g")
            }
            Stepper(tr("Added mass (bag, weights)"), "${model.extraMass.fixed(0)} g", { model.extraMass = max(0.0, model.extraMass - 5) }, { model.extraMass = min(2000.0, model.extraMass + 5) })
            Row(Modifier.fillMaxWidth()) {
                Text(tr("Total"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text("${(model.mass * 1000).fixed(0)} g", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = model::reset) {
                Icon(Icons.Filled.Refresh, null)
                Text(" " + tr("Reset"))
            }
        }
        Card { RecordControls(model.recorder) }
    }
}

// Friction

data class FrictionTrial(val angle: Double, val staticFriction: Double, val kineticFriction: Double?)

class FrictionModel {
    var angle by mutableDoubleStateOf(0.0)
        private set
    var downSlope by mutableDoubleStateOf(0.0)
        private set
    var sliding by mutableStateOf(false)
        private set
    val trials = mutableStateListOf<FrictionTrial>()
    val history = History(listOf("θ", "a"), listOf(Palette.green, Palette.orange), window = 15.0)
    var frame by mutableIntStateOf(0)
        private set
    private val detector = SlideDetector()
    private val angleFilter = LowPassFilter(0.1, 0.01)
    private val throttle = Throttle(20.0)
    private var start: Double? = null

    fun receive(s: MotionSample) {
        val t0 = start ?: s.time
        start = t0
        // The phone's own (physical) acceleration: down the slope is positive when it slides.
        val (rawAngle, along) = SlideDetector.inclineComponents(s.gravity, s.linearAcceleration)
        val smoothed = angleFilter(rawAngle)
        detector.process(s.time, smoothed, along)?.let { trials.add(0, FrictionTrial(it.angle, it.staticFriction, it.kineticFriction)) }
        history.append(s.time - t0, smoothed.degrees, along)
        if (throttle.ready(s.time)) {
            angle = smoothed
            downSlope = along
            sliding = detector.isSliding
            frame++
        }
    }

    /** Records the current angle as a trial (for when the slide wasn't caught automatically). */
    fun capture() = trials.add(0, FrictionTrial(angle, Mechanics.staticFriction(angle), null))

    fun clear() {
        trials.clear()
        detector.reset()
    }

    val averageStatic get() = if (trials.isEmpty()) null else Statistics.mean(trials.map { it.staticFriction })
    val averageKinetic get() = trials.mapNotNull { it.kineticFriction }.takeIf { it.isNotEmpty() }?.let { Statistics.mean(it) }
}

@Composable
fun FrictionLab(onBack: () -> Unit) {
    val model = remember { FrictionModel() }
    CollectMotion(MotionScenario.SLIDE) { model.receive(it) }
    ToolScaffold(ToolID.FRICTION, onBack) {
        Card {
            BigReadout(
                model.angle.degrees.fixed(1), "°", caption = if (model.sliding) tr("Sliding!") else tr("Incline angle"),
                tint = if (model.sliding) Palette.orange else Color.Unspecified,
            )
            StatGrid(2, listOf(Stat("tan θ", tan(model.angle).fixed(3)), Stat(tr("Down-slope acceleration"), model.downSlope.signed(2), "m/s²")))
            OutlinedButton(onClick = { model.capture() }) {
                Icon(Icons.Filled.PanTool, null)
                Text(" " + tr("Capture this angle"))
            }
        }
        Card {
            model.frame
            LiveChart(model.history.series(), xDomain = model.history.xDomain)
            Caption(tr("Green: angle (°). Orange: acceleration down the slope (m/s²)."))
        }
        Card(tr("Trials")) {
            if (model.trials.isEmpty()) {
                Caption(tr("Raise the board slowly until the phone slides. Each slide is added here."))
            } else {
                TrialRow("θ", "μs", "μk", header = true)
                model.trials.forEach { TrialRow("${it.angle.degrees.fixed(1)}°", it.staticFriction.fixed(3), it.kineticFriction.fixedOrDash(3)) }
                HorizontalDivider()
                TrialRow(tr("Average"), model.averageStatic.fixedOrDash(3), model.averageKinetic.fixedOrDash(3), bold = true)
                TextButton(onClick = model::clear) { Text(tr("Clear"), color = Palette.red) }
            }
        }
    }
}

@Composable
private fun TrialRow(a: String, b: String, c: String, header: Boolean = false, bold: Boolean = false) {
    val color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val weight = if (header || bold) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth()) {
        Text(a, Modifier.weight(1f), color = color, fontWeight = weight)
        Text(b, Modifier.weight(1f), color = color, fontWeight = weight, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Text(c, Modifier.weight(1f), color = color, fontWeight = weight, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

// Free fall

data class FallResult(val drop: Boolean, val duration: Double) {
    val height get() = if (drop) Mechanics.fallHeight(duration) else Mechanics.STANDARD_GRAVITY * duration * duration / 8
    /** Impact speed for a drop, launch speed for a toss. */
    val speed get() = if (drop) Mechanics.impactSpeed(duration) else Mechanics.STANDARD_GRAVITY * duration / 2
}

class FreeFallModel {
    var drop by mutableStateOf(true)
    var falling by mutableStateOf(false)
        private set
    val results = mutableStateListOf<FallResult>()
    val history = History(listOf("|a|"), listOf(Palette.green), window = 6.0)
    var frame by mutableIntStateOf(0)
        private set
    private val detector = FreeFallDetector()
    private val throttle = Throttle(20.0)
    private var start: Double? = null

    fun receive(s: MotionSample) {
        val t0 = start ?: s.time
        start = t0
        // What the accelerometer reads: almost nothing while falling.
        val magnitude = s.specificForce.length
        detector.process(s.time, magnitude)?.takeIf { it.duration < 3 }?.let { results.add(0, FallResult(drop, it.duration)) }
        history.append(s.time - t0, magnitude)
        if (throttle.ready(s.time)) {
            falling = detector.isFalling
            frame++
        }
    }
}

@Composable
fun FreeFallLab(onBack: () -> Unit) {
    val model = remember { FreeFallModel() }
    CollectMotion(MotionScenario.FREE_FALL) { model.receive(it) }
    ToolScaffold(ToolID.FREE_FALL, onBack) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Palette.orange)
                Spacer(Modifier.width(8.dp))
                Text(tr("Only drop the phone onto something soft, like a bed or a thick cushion, from a low height."), color = Palette.orange, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            }
        }
        Card {
            val last = model.results.firstOrNull()
            if (last != null) {
                BigReadout((last.height * 100).fixed(1), "cm", caption = if (last.drop) tr("Drop height") else tr("Height of the throw"))
                StatGrid(
                    2,
                    listOf(
                        Stat(tr("Time in the air"), (last.duration * 1000).fixed(0), "ms"),
                        Stat(if (last.drop) tr("Impact speed") else tr("Launch speed"), last.speed.fixed(2), "m/s"),
                    ),
                )
            } else {
                BigReadout("—", "cm", caption = if (model.falling) tr("Falling…") else tr("Waiting for a fall"))
            }
        }
        Card(tr("Total acceleration")) {
            model.frame
            LiveChart(model.history.series(), yLabel = "g", yDomain = 0.0..3.0, xDomain = model.history.xDomain)
        }
        Card {
            Segmented(listOf(true, false), model.drop, { if (it) tr("Drop") else tr("Toss and catch") }) { model.drop = it }
            Text(if (model.drop) "h = ½gt²" else tr("h = gt²/8 (up and down)"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (model.results.isNotEmpty()) {
            Card(tr("Results")) {
                model.results.forEach { r ->
                    Row(Modifier.fillMaxWidth()) {
                        Text("${(r.duration * 1000).fixed(0)} ms", Modifier.weight(1f))
                        Text("${(r.height * 100).fixed(1)} cm", fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = { model.results.clear() }) { Text(tr("Clear"), color = Palette.red) }
            }
        }
    }
}

// Vibrometer

class VibrometerModel {
    var spectrum by mutableStateOf<ChartSeries?>(null)
        private set
    var dominant by mutableStateOf<Pair<Double, Double>?>(null)
        private set
    var rms by mutableDoubleStateOf(0.0)
        private set
    var peak by mutableDoubleStateOf(0.0)
        private set
    /** Sample rate in use, Hz (measured from the first readings, then fixed). */
    var rate by mutableStateOf<Double?>(null)
        private set
    var axis by mutableIntStateOf(2)
        private set
    val history = History(listOf("a"), listOf(Palette.green), capacity = 3000, window = 5.0)
    var frame by mutableIntStateOf(0)
        private set
    private val intervals = ArrayList<Double>()
    private var lastTime: Double? = null
    private var axes = List(3) { DoubleRing(4096) }
    private var resamplers: List<UniformResampler>? = null
    private var analyzers: List<SpectrumAnalyzer> = emptyList()
    private val throttle = Throttle(20.0)
    private val analysisThrottle = Throttle(4.0)
    private var start: Double? = null
    val recorder = Recorder("vibration", listOf("x (m/s²)", "y (m/s²)", "z (m/s²)"))

    /** [a] is the accelerometer reading in g, at the phone's fastest rate. */
    fun receive(time: Double, a: dev.local.physicstoolbox.core.signal.Vec3) {
        val t0 = start ?: time
        start = t0
        lastTime?.let { intervals.add(time - it) }
        lastTime = time
        val ms2 = a * Mechanics.STANDARD_GRAVITY
        recorder.append(time, ms2.x, ms2.y, ms2.z)
        if (resamplers == null) {
            if (intervals.size < 200) return
            // Round the measured rate to 10 Hz and resample onto that exact grid.
            val r = max(20.0, round(1 / intervals.sorted()[intervals.size / 2] / 10) * 10)
            rate = r
            resamplers = List(3) { UniformResampler(r) }
            // Results start after 1.28 s and sharpen to about 5 s windows.
            analyzers = listOf(128, 256, 512, 1024, 2048, 4096).filter { it / r <= 6 || it == 128 }.map { SpectrumAnalyzer(it) }
        }
        val rs = resamplers!!
        val xs = rs[0].add(time, ms2.x)
        val ys = rs[1].add(time, ms2.y)
        val zs = rs[2].add(time, ms2.z)
        for (i in xs.indices) {
            axes[0].append(xs[i])
            axes[1].append(ys[i])
            axes[2].append(zs[i])
        }
        history.append(time - t0, ms2[axis] - meanOf(axes[axis]))
        if (analysisThrottle.ready(time)) analyse()
        if (throttle.ready(time)) frame++
    }

    private fun meanOf(ring: DoubleRing): Double = if (ring.count == 0) 0.0 else Statistics.mean(ring.suffix(min(ring.count, 256)))

    private fun analyse() {
        val r = rate ?: return
        val analyzer = analyzers.lastOrNull { it.size <= axes[0].count } ?: return
        // The axis with the most vibration.
        val sd = axes.map { Statistics.standardDeviation(it.suffix(analyzer.size)) }
        axis = sd.indices.maxBy { sd[it] }
        val x = axes[axis].suffix(analyzer.size)
        val m = Statistics.mean(x)
        val centred = DoubleArray(x.size) { x[it] - m }
        rms = Statistics.rms(centred)
        peak = centred.maxOf { abs(it) }
        val amplitudes = analyzer.amplitudes(centred)
        val n = amplitudes.size - 1
        spectrum = ChartSeries("a", Palette.green, DoubleArray(n) { analyzer.frequency(it + 1.0, r) }, DoubleArray(n) { amplitudes[it + 1].toDouble() })
        val p = SpectrumAnalyzer.peak(amplitudes, max(3, (1.5 * analyzer.size / r).toInt()))
        dominant = if (p != null && p.amplitude > 0.005) analyzer.frequency(p.bin, r) to p.amplitude.toDouble() else null
    }

    val axisName get() = listOf("x", "y", "z")[axis]

    /** Displacement amplitude at the dominant frequency: x = a/(2πf)². */
    val displacement: Double? get() = dominant?.takeIf { it.first > 0 }?.let { val w = 2 * PI * it.first; it.second / (w * w) }
}

@Composable
fun VibrometerTool(onBack: () -> Unit) {
    val model = remember { VibrometerModel() }
    WhileStarted { MotionService.fastAccelerometer().collect { (t, a) -> model.receive(t, a) } }
    ToolScaffold(ToolID.VIBROMETER, onBack) {
        Card {
            BigReadout(model.dominant?.first.fixedOrDash(1), "Hz", caption = tr("Main vibration frequency"))
            StatGrid(
                3,
                listOf(
                    Stat("RMS", model.rms.fixed(3), "m/s²"),
                    Stat(tr("Peak"), model.peak.fixed(3), "m/s²"),
                    Stat(tr("Displacement"), model.displacement?.let { (it * 1000).fixed(2) } ?: "—", "mm"),
                ),
            )
        }
        val nyquist = (model.rate ?: MotionService.maxAccelerometerRate) / 2
        Card(trf("Spectrum (0–%s Hz)", nyquist.fixed(0))) {
            model.frame
            val s = model.spectrum
            if (s != null) LiveChart(listOf(s), xLabel = "Hz", yLabel = "m/s²", xDomain = 0.0..nyquist, bars = true, maxPoints = 600)
            else Caption(tr("Measuring the sample rate…"))
        }
        Card {
            LiveChart(model.history.series(), yLabel = "m/s²", xDomain = model.history.xDomain, height = 140.dp, maxPoints = 500)
            Caption(trf("Axis with the most vibration: %s", model.axisName))
            Caption(
                model.rate?.let { trf("Sample rate %s Hz: vibrations up to %s Hz are measured.", it.fixed(0), (it / 2).fixed(0)) }
                    ?: tr("Measuring the sample rate…"),
            )
            if (AppEnvironment.isSimulated) Caption(tr("Demo: a washing machine at 24.5 Hz with harmonics."))
        }
        Card { RecordControls(model.recorder) }
    }
}
