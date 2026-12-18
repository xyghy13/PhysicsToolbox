package dev.local.physicstoolbox.tools

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.core.dsp.FrequencyWeighting
import dev.local.physicstoolbox.core.dsp.MusicalNote
import dev.local.physicstoolbox.core.dsp.OnsetDetector
import dev.local.physicstoolbox.core.dsp.PitchDetector
import dev.local.physicstoolbox.core.dsp.ScopeTrigger
import dev.local.physicstoolbox.core.dsp.SoundLevelMeter
import dev.local.physicstoolbox.core.dsp.SpectrumAnalyzer
import dev.local.physicstoolbox.core.dsp.Sweep
import dev.local.physicstoolbox.core.dsp.TimeWeighting
import dev.local.physicstoolbox.core.dsp.Waveform
import dev.local.physicstoolbox.core.dsp.decibels
import dev.local.physicstoolbox.core.signal.Statistics
import dev.local.physicstoolbox.home.ToolID
import dev.local.physicstoolbox.sensors.AudioInputService
import dev.local.physicstoolbox.sensors.AudioScenario
import dev.local.physicstoolbox.sensors.AudioState
import dev.local.physicstoolbox.sensors.ToneEngine
import dev.local.physicstoolbox.ui.BigReadout
import dev.local.physicstoolbox.ui.ButtonRow
import dev.local.physicstoolbox.ui.Caption
import dev.local.physicstoolbox.ui.Card
import dev.local.physicstoolbox.ui.ChartSeries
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
import dev.local.physicstoolbox.ui.ToolScaffold
import dev.local.physicstoolbox.ui.WhileStarted
import dev.local.physicstoolbox.ui.fixed
import dev.local.physicstoolbox.ui.fixedOrDash
import dev.local.physicstoolbox.ui.signed
import dev.local.physicstoolbox.ui.tr
import dev.local.physicstoolbox.ui.trf
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/** The newest [capacity] samples. */
class FloatWindow(private val capacity: Int) {
    var data = FloatArray(0)
        private set

    fun append(new: FloatArray) {
        val total = data.size + new.size
        data = if (total <= capacity) data + new else {
            val out = FloatArray(capacity)
            val keep = capacity - min(new.size, capacity)
            System.arraycopy(data, data.size - keep, out, 0, keep)
            System.arraycopy(new, new.size - (capacity - keep), out, keep, capacity - keep)
            out
        }
    }

    val size get() = data.size
    fun last(n: Int): FloatArray = data.copyOfRange(max(0, data.size - n), data.size)
}

/** Asks for the microphone, then runs it while the screen is started. */
@Composable
fun AudioTool(
    scenario: AudioScenario,
    onState: (AudioState) -> Unit,
    state: AudioState,
    process: (FloatArray, Double) -> Unit,
    content: @Composable () -> Unit,
) {
    RequirePermissions(listOf(Manifest.permission.RECORD_AUDIO), tr("Microphone access is off. Allow it to use the sound tools.")) {
        WhileStarted { AudioInputService.pump(scenario, onState, process) }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state == AudioState.FAILED) Notice(tr("The microphone couldn't be started. Another app may be using it."))
            content()
        }
    }
}

// Sound level meter

class SoundMeterModel {
    companion object {
        /** dB SPL of a full-scale signal on the unprocessed input; calibrate per phone. */
        const val DEFAULT_OFFSET = 120.0

        fun comparison(dB: Double): String = when {
            dB < 25 -> tr("Very quiet, like a recording studio")
            dB < 40 -> tr("Quiet, like a library")
            dB < 55 -> tr("Moderate, like a quiet office")
            dB < 70 -> tr("Conversation")
            dB < 85 -> tr("Loud, like busy traffic")
            dB < 100 -> tr("Very loud: limit exposure")
            else -> tr("Painfully loud: protect your hearing")
        }
    }

    var state by mutableStateOf(AudioState.STARTING)
    var weighting by mutableStateOf(FrequencyWeighting.A)
        private set
    var timeWeighting by mutableStateOf(TimeWeighting.FAST)
        private set
    /** dB SPL = dBFS + offset. */
    var offset by mutableDoubleStateOf(AppSettings.calibration("sound.offset", DEFAULT_OFFSET))
        private set
    var level by mutableDoubleStateOf(-160.0)
        private set
    var leq by mutableDoubleStateOf(-160.0)
        private set
    var maxLevel by mutableDoubleStateOf(-160.0)
        private set
    var minLevel by mutableDoubleStateOf(-160.0)
        private set
    var peak by mutableDoubleStateOf(-160.0)
        private set
    val times = mutableStateListOf<Double>()
    val levels = mutableStateListOf<Double>()
    private var meter: SoundLevelMeter? = null
    private var elapsed = 0.0
    private var lastPoint = -1.0
    val recorder = Recorder("sound-level", listOf("level (dB)", "Leq (dB)"), minimumInterval = 0.1)

    fun changeWeighting(w: FrequencyWeighting) { weighting = w; meter?.setWeighting(w) }
    fun changeTimeWeighting(w: TimeWeighting) { timeWeighting = w; meter?.timeWeighting = w }
    fun changeOffset(value: Double) {
        offset = value
        AppSettings.setCalibration("sound.offset", value)
    }

    fun process(samples: FloatArray, rate: Double) {
        val m = meter?.takeIf { it.sampleRate == rate } ?: SoundLevelMeter(rate, weighting, timeWeighting).also { meter = it }
        m.process(samples)
        elapsed += samples.size / rate
        level = m.level + offset
        leq = m.leq + offset
        maxLevel = m.maxLevel + offset
        minLevel = m.minLevel + offset
        peak = m.peakLevel + offset
        if (elapsed - lastPoint >= 0.1) {
            lastPoint = elapsed
            times.add(elapsed)
            levels.add(level)
            if (times.size > 600) { times.removeAt(0); levels.removeAt(0) }
        }
        recorder.append(elapsed, level, leq)
    }

    fun reset() = meter?.reset()

    /** Sets the offset so the current reading matches a reference meter. */
    fun calibrate(reference: Double) = changeOffset(offset + reference - if (timeWeighting == TimeWeighting.SLOW) level else leq)

    val unitLabel get() = "dB(${weighting.label})"
}

@Composable
fun SoundMeterTool(onBack: () -> Unit) {
    val model = remember { SoundMeterModel() }
    var showCalibration by remember { mutableStateOf(false) }
    var reference by remember { mutableDoubleStateOf(94.0) }
    ToolScaffold(ToolID.SOUND_METER, onBack) {
        AudioTool(AudioScenario.TONE, { model.state = it }, model.state, model::process) {
            Card {
                BigReadout(
                    model.level.fixed(1), model.unitLabel,
                    tint = when {
                        model.level < 70 -> Color.Unspecified
                        model.level < 85 -> Palette.orange
                        else -> Palette.red
                    },
                )
                LevelGauge(((model.level.coerceIn(20.0, 120.0) - 20) / 100).toFloat())
                Caption(SoundMeterModel.comparison(model.level))
                StatGrid(
                    4,
                    listOf(
                        Stat("Leq", model.leq.fixed(1)), Stat(tr("Max"), model.maxLevel.fixed(1)),
                        Stat(tr("Min"), model.minLevel.fixed(1)), Stat(tr("Peak"), model.peak.fixed(1)),
                    ),
                )
            }
            Card {
                val last = model.times.lastOrNull() ?: 0.0
                LiveChart(
                    listOf(ChartSeries("L", Palette.pink, model.times.toDoubleArray(), model.levels.toDoubleArray())),
                    yLabel = model.unitLabel, yDomain = 20.0..120.0, xDomain = max(0.0, last - 30)..max(30.0, last),
                )
            }
            Card {
                Segmented(FrequencyWeighting.entries, model.weighting, { it.label }) { model.changeWeighting(it) }
                Segmented(TimeWeighting.entries, model.timeWeighting, { if (it == TimeWeighting.FAST) tr("Fast") else tr("Slow") }) { model.changeTimeWeighting(it) }
                ButtonRow {
                    OutlinedButton(onClick = { model.reset() }) {
                        Icon(Icons.Filled.Refresh, null)
                        Text(" " + tr("Reset"))
                    }
                    OutlinedButton(onClick = { showCalibration = !showCalibration }) {
                        Icon(Icons.Filled.Tune, null)
                        Text(" " + tr("Calibrate"))
                    }
                }
            }
            if (showCalibration) {
                Card(tr("Calibration")) {
                    Stepper(tr("Offset"), "${model.offset.fixed(1)} dB", { model.changeOffset(max(60.0, model.offset - 0.5)) }, { model.changeOffset(min(160.0, model.offset + 0.5)) })
                    TextButton(onClick = { model.changeOffset(SoundMeterModel.DEFAULT_OFFSET) }) { Text(tr("Restore default")) }
                    Caption(tr("The offset converts the microphone's digital level into sound pressure level. Each phone differs a little."))
                    HorizontalDivider()
                    Stepper(tr("Reference reading"), "${reference.fixed(1)} dB", { reference = max(30.0, reference - 0.5) }, { reference = min(130.0, reference + 0.5) })
                    Button(onClick = { model.calibrate(reference) }) { Text(tr("Match the current reading")) }
                    Caption(tr("Play a steady sound (or use a 94 dB calibrator), read a reference sound level meter next to the phone, enter its value and tap Match."))
                }
            }
            if (!AudioInputService.supportsUnprocessed && !dev.local.physicstoolbox.AppEnvironment.isSimulated) {
                Caption(tr("This phone has no unprocessed microphone input; the voice-recognition input is used, which may filter low frequencies."))
            }
            Card { RecordControls(model.recorder) }
        }
    }
}

@Composable
fun LevelGauge(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(Brush.horizontalGradient(listOf(Palette.green, Palette.yellow, Palette.orange, Palette.red)), RoundedCornerShape(5.dp)),
        )
    }
}

// Spectrum analyzer

class SpectrumModel {
    companion object {
        const val BAND_COUNT = 160
        const val MIN_FREQUENCY = 20.0
        const val MAX_FREQUENCY = 20_000.0
        const val HISTORY = 180

        fun bandEdge(i: Double) = MIN_FREQUENCY * (MAX_FREQUENCY / MIN_FREQUENCY).pow(i / BAND_COUNT)

        /** Dark blue → magenta → orange → yellow. */
        fun colormap(v: Double): Int {
            val stops = arrayOf(doubleArrayOf(0.02, 0.02, 0.1), doubleArrayOf(0.35, 0.05, 0.45), doubleArrayOf(0.85, 0.2, 0.4), doubleArrayOf(1.0, 0.6, 0.1), doubleArrayOf(1.0, 1.0, 0.6))
            val x = v * (stops.size - 1)
            val i = min(x.toInt(), stops.size - 2)
            val f = x - i
            fun mix(c: Int) = ((stops[i][c] + (stops[i + 1][c] - stops[i][c]) * f) * 255).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (mix(0) shl 16) or (mix(1) shl 8) or mix(2)
        }
    }

    var state by mutableStateOf(AudioState.STARTING)
    var spectrogram by mutableStateOf(false)
    var fftSize by mutableIntStateOf(4096)
        private set
    var peakHold by mutableStateOf(false)
        private set
    var freeze by mutableStateOf(false)
    var bands by mutableStateOf(FloatArray(0))
        private set
    var held by mutableStateOf(FloatArray(0))
        private set
    var peakFrequency by mutableStateOf<Double?>(null)
        private set
    var peakLevel by mutableFloatStateOf(-160f)
        private set
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    private var analyzer = SpectrumAnalyzer(4096)
    private val samples = FloatWindow(16_384)
    private val rows = ArrayDeque<FloatArray>()
    private val pixels = IntArray(HISTORY * BAND_COUNT)
    private val bitmap = Bitmap.createBitmap(HISTORY, BAND_COUNT, Bitmap.Config.ARGB_8888)

    fun changeFftSize(n: Int) { fftSize = n; analyzer = SpectrumAnalyzer(n) }
    fun changePeakHold(on: Boolean) { peakHold = on; held = FloatArray(0) }

    fun process(new: FloatArray, rate: Double) {
        samples.append(new)
        if (freeze || samples.size < analyzer.size) return
        val amplitudes = analyzer.amplitudes(samples.last(analyzer.size))
        // Resample to log-spaced bands: the strongest bin in each band (or interpolate when bins are wider than bands).
        val out = FloatArray(BAND_COUNT)
        val binWidth = rate / analyzer.size
        for (i in 0 until BAND_COUNT) {
            val lo = bandEdge(i.toDouble())
            val hi = bandEdge(i + 1.0)
            val b0 = max(1, (lo / binWidth).toInt())
            val b1 = min(amplitudes.size - 1, (hi / binWidth).toInt())
            var a = 0f
            if (b1 >= b0) for (b in b0..b1) a = max(a, amplitudes[b])
            else a = amplitudes[min(amplitudes.size - 1, max(1, ((lo + hi) / 2 / binWidth).toInt()))]
            out[i] = decibels(a)
        }
        bands = out
        if (peakHold) held = if (held.isEmpty()) out else FloatArray(BAND_COUNT) { max(held[it], out[it]) }
        val minBin = max(1, (40 / binWidth).toInt())
        val peak = SpectrumAnalyzer.peak(amplitudes, minBin)
        if (peak != null && decibels(peak.amplitude) > -80) {
            peakFrequency = analyzer.frequency(peak.bin, rate)
            peakLevel = decibels(peak.amplitude)
        } else {
            peakFrequency = null
        }
        rows.addLast(out)
        while (rows.size > HISTORY) rows.removeFirst()
        if (spectrogram) image = render()
    }

    /** Time runs left to right, frequency bottom to top. */
    private fun render(): ImageBitmap {
        pixels.fill(0xFF000000.toInt())
        val offset = HISTORY - rows.size
        rows.forEachIndexed { x, row ->
            row.forEachIndexed { i, db ->
                val v = ((db + 100) / 80).toDouble().coerceIn(0.0, 1.0) // −100…−20 dBFS
                pixels[(BAND_COUNT - 1 - i) * HISTORY + x + offset] = colormap(v)
            }
        }
        bitmap.setPixels(pixels, 0, HISTORY, 0, 0, HISTORY, BAND_COUNT)
        return bitmap.asImageBitmap()
    }
}

@Composable
fun SpectrumTool(onBack: () -> Unit) {
    val model = remember { SpectrumModel() }
    ToolScaffold(ToolID.SPECTRUM, onBack) {
        AudioTool(AudioScenario.TONE, { model.state = it }, model.state, model::process) {
            Card {
                val f = model.peakFrequency
                StatGrid(
                    3,
                    if (f != null) listOf(
                        Stat(tr("Peak"), if (f >= 1000) (f / 1000).fixed(3) else f.fixed(1), if (f >= 1000) "kHz" else "Hz"),
                        Stat(tr("Note"), MusicalNote(f).fullName),
                        Stat(tr("Level"), model.peakLevel.toDouble().fixed(0), "dBFS"),
                    ) else listOf(Stat(tr("Peak"), "—")),
                )
                Segmented(listOf(false, true), model.spectrogram, { if (it) tr("Spectrogram") else tr("Spectrum") }) { model.spectrogram = it }
                if (model.spectrogram) SpectrogramView(model.image) else SpectrumChart(model.bands, if (model.peakHold) model.held else null)
            }
            Card {
                Segmented(listOf(2048, 4096, 8192, 16384), model.fftSize, { "$it" }) { model.changeFftSize(it) }
                Caption(trf("Resolution %s Hz, window %s ms", (48_000.0 / model.fftSize).fixed(1), (model.fftSize / 48.0).fixed(0)))
                ButtonRow {
                    FilterChip(model.peakHold, { model.changePeakHold(!model.peakHold) }, label = { Text(tr("Peak hold")) })
                    FilterChip(model.freeze, { model.freeze = !model.freeze }, label = { Text(tr("Freeze")) }, leadingIcon = { Icon(Icons.Filled.Pause, null) })
                }
            }
        }
    }
}

/** Spectrum on a log frequency axis, −120…0 dBFS. */
@Composable
fun SpectrumChart(bands: FloatArray, held: FloatArray?) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val style = TextStyle(fontSize = 10.sp, color = ink)
    Canvas(Modifier.fillMaxWidth().height(260.dp)) {
        val bottom = size.height - 16.dp.toPx()
        val right = size.width - 28.dp.toPx()
        fun x(f: Double) = (ln(f / SpectrumModel.MIN_FREQUENCY) / ln(SpectrumModel.MAX_FREQUENCY / SpectrumModel.MIN_FREQUENCY) * right).toFloat()
        fun y(db: Float) = ((-db.coerceIn(-120f, 0f)) / 120f * bottom)
        listOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10_000.0, 20_000.0).forEach { f ->
            drawLine(grid, Offset(x(f), 0f), Offset(x(f), bottom))
            val l = measurer.measure(if (f >= 1000) "${(f / 1000).toInt()}k" else "${f.toInt()}", style)
            drawText(l, topLeft = Offset((x(f) - l.size.width / 2).coerceIn(0f, right - l.size.width), bottom + 2.dp.toPx()))
        }
        for (db in listOf(0f, -20f, -40f, -60f, -80f, -100f, -120f)) {
            drawLine(grid, Offset(0f, y(db)), Offset(right, y(db)))
            val l = measurer.measure(db.toInt().toString(), style)
            drawText(l, topLeft = Offset(right + 4.dp.toPx(), (y(db) - l.size.height / 2).coerceIn(0f, bottom - l.size.height)))
        }
        drawText(measurer.measure("Hz", style), topLeft = Offset(right + 4.dp.toPx(), bottom + 2.dp.toPx()))
        if (bands.isNotEmpty()) {
            val path = Path()
            path.moveTo(0f, bottom)
            bands.forEachIndexed { i, db -> path.lineTo(x(SpectrumModel.bandEdge(i + 0.5)), y(db)) }
            path.lineTo(right, bottom)
            path.close()
            drawPath(path, Brush.verticalGradient(listOf(Palette.pink.copy(alpha = 0.6f), Palette.pink.copy(alpha = 0.1f)), 0f, bottom))
        }
        if (held != null && held.isNotEmpty()) {
            val path = Path()
            held.forEachIndexed { i, db -> if (i == 0) path.moveTo(x(SpectrumModel.bandEdge(i + 0.5)), y(db)) else path.lineTo(x(SpectrumModel.bandEdge(i + 0.5)), y(db)) }
            drawPath(path, Palette.orange, style = Stroke(1.dp.toPx()))
        }
        drawText(measurer.measure("dBFS", style), topLeft = Offset(4.dp.toPx(), 2.dp.toPx()))
    }
}

@Composable
private fun SpectrogramView(image: ImageBitmap?) {
    Column {
        Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
            if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Column(Modifier.fillMaxHeight().padding(4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf("20k", "1k", "20").forEach { Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp) }
            }
        }
        Caption(tr("Last 6 seconds; frequency on a log scale (Hz)."))
    }
}

// Oscilloscope

class OscilloscopeModel {
    var state by mutableStateOf(AudioState.STARTING)
    /** Visible time span in milliseconds. */
    var span by mutableDoubleStateOf(10.0)
    var gain by mutableDoubleStateOf(1.0)
    var autoGain by mutableStateOf(true)
    var freeze by mutableStateOf(false)
    var trace by mutableStateOf(FloatArray(0))
        private set
    var frequency by mutableStateOf<Double?>(null)
        private set
    var peak by mutableFloatStateOf(0f)
        private set
    private val buffer = FloatWindow(16_384)
    private var detector: PitchDetector? = null

    fun process(new: FloatArray, rate: Double) {
        buffer.append(new)
        if (freeze) return
        val count = (span / 1000 * rate).toInt()
        if (buffer.size <= count * 2) return
        val data = buffer.data
        // Trigger on a rising zero crossing in the older half, so a full window follows it.
        val searchEnd = data.size - count
        val searchStart = max(1, searchEnd - count * 2)
        val start = ScopeTrigger.risingEdge(data, 0f, searchStart, searchEnd) ?: searchEnd
        val t = data.copyOfRange(start, start + count)
        trace = t
        peak = t.maxOf { abs(it) }
        if (autoGain) gain = if (peak > 1e-4f) min(1000.0, 0.8 / peak) else 1.0
        val d = detector?.takeIf { it.sampleRate == rate } ?: PitchDetector(rate).also { detector = it }
        frequency = d.detect(buffer.last(4096))?.frequency
    }
}

@Composable
fun OscilloscopeTool(onBack: () -> Unit) {
    val model = remember { OscilloscopeModel() }
    ToolScaffold(ToolID.OSCILLOSCOPE, onBack) {
        AudioTool(AudioScenario.TONE, { model.state = it }, model.state, model::process) {
            Card {
                ScopeScreen(model.trace, model.gain, Modifier.fillMaxWidth().height(260.dp))
                StatGrid(
                    3,
                    listOf(
                        Stat(tr("Frequency"), model.frequency.fixedOrDash(1), "Hz"),
                        Stat(tr("Peak"), decibels(model.peak).toDouble().fixed(1), "dBFS"),
                        Stat(tr("Per division"), (model.span / 10).fixed(if (model.span < 10) 1 else 0), "ms"),
                    ),
                )
            }
            Card {
                Segmented(listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0), model.span, { "${it.toInt()} ms" }) { model.span = it }
                LabeledSwitch(tr("Automatic gain"), model.autoGain) { model.autoGain = it }
                if (!model.autoGain) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Gain"))
                        Spacer(Modifier.width(12.dp))
                        Slider(log10(model.gain).toFloat(), { model.gain = 10.0.pow(it.toDouble()) }, valueRange = 0f..3f)
                    }
                }
                FilterChip(model.freeze, { model.freeze = !model.freeze }, label = { Text(tr("Freeze")) }, leadingIcon = { Icon(Icons.Filled.Pause, null) })
            }
        }
    }
}

/** Oscilloscope graticule (10 × 8 divisions) with the trace. */
@Composable
fun ScopeScreen(trace: FloatArray, gain: Double, modifier: Modifier = Modifier) {
    val green = Color(0xFF34C759)
    Canvas(modifier) {
        drawRoundRect(Color.Black, cornerRadius = CornerRadius(10.dp.toPx()))
        for (i in 0..10) drawLine(green.copy(alpha = 0.2f), Offset(size.width * i / 10, 0f), Offset(size.width * i / 10, size.height), 0.5f)
        for (j in 0..8) drawLine(green.copy(alpha = 0.2f), Offset(0f, size.height * j / 8), Offset(size.width, size.height * j / 8), 0.5f)
        drawLine(green.copy(alpha = 0.4f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1f)
        if (trace.size < 2) return@Canvas
        val path = Path()
        val step = max(1, trace.size / (size.width * 2).toInt())
        var i = 0
        while (i < trace.size) {
            val x = size.width * i / (trace.size - 1)
            val v = (trace[i] * gain).coerceIn(-1.0, 1.0)
            val y = (size.height / 2 - v * size.height / 2).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            i += step
        }
        drawPath(path, green, style = Stroke(2.dp.toPx()))
    }
}

// Tuner

class TunerModel {
    var state by mutableStateOf(AudioState.STARTING)
    var a4 by mutableDoubleStateOf(440.0)
    var frequency by mutableStateOf<Double?>(null)
        private set
    private val recent = ArrayDeque<Double>()
    private var buffer = FloatArray(0)
    private var detector: PitchDetector? = null
    private var silentFrames = 0

    fun process(new: FloatArray, rate: Double) {
        val d = detector?.takeIf { it.sampleRate == rate } ?: PitchDetector(rate, 40.0, 2000.0, 0.12).also { detector = it }
        val frame = d.preferredFrameLength
        buffer = (buffer + new).let { if (it.size > frame) it.copyOfRange(it.size - frame, it.size) else it }
        if (buffer.size < frame) return
        val rms = sqrt(buffer.fold(0f) { s, v -> s + v * v } / frame)
        val pitch = if (rms > 0.003f) d.detect(buffer) else null
        if (pitch != null && pitch.clarity > 0.85) {
            silentFrames = 0
            recent.addLast(pitch.frequency)
            if (recent.size > 5) recent.removeFirst()
            // Median of the last few estimates removes octave slips.
            frequency = recent.sorted()[recent.size / 2]
        } else {
            silentFrames++
            if (silentFrames > 15) {
                frequency = null
                recent.clear()
            }
        }
    }

    val note: MusicalNote? get() = frequency?.let { MusicalNote(it, a4) }
}

@Composable
fun TunerTool(onBack: () -> Unit) {
    val model = remember { TunerModel() }
    ToolScaffold(ToolID.TUNER, onBack) {
        AudioTool(AudioScenario.TONE, { model.state = it }, model.state, model::process) {
            Card {
                val note = model.note
                val inTune = note != null && abs(note.cents) < 5
                Text(
                    note?.fullName ?: "—", fontSize = 96.sp, fontWeight = FontWeight.Bold,
                    color = if (inTune) Palette.green else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                CentsMeter(note?.cents, Modifier.fillMaxWidth().height(80.dp))
                StatGrid(
                    3,
                    listOf(
                        Stat(tr("Frequency"), model.frequency.fixedOrDash(2), "Hz"),
                        Stat(tr("Cents"), note?.cents?.signed(0) ?: "—"),
                        Stat(tr("Target"), note?.let { MusicalNote.frequency(it.midi, model.a4).fixed(2) } ?: "—", "Hz"),
                    ),
                )
            }
            Card {
                Stepper(tr("Reference A4"), "${model.a4.fixed(0)} Hz", { model.a4 = max(415.0, model.a4 - 1) }, { model.a4 = min(466.0, model.a4 + 1) })
            }
        }
    }
}

/** Needle from −50 to +50 cents. */
@Composable
fun CentsMeter(cents: Double?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        for (i in -5..5) {
            val x = w / 2 + i * w / 11
            val len = if (i % 5 == 0) h * 0.5f else h * 0.3f
            drawLine(if (i == 0) Palette.green else ink.copy(alpha = 0.5f), Offset(x, h * 0.3f - len / 2), Offset(x, h * 0.3f + len / 2), if (i == 0) 3.dp.toPx() else 1.5.dp.toPx())
        }
        listOf(-5 to "−50", 0 to "0", 5 to "+50").forEach { (i, label) ->
            val l = measurer.measure(label, TextStyle(fontSize = 11.sp, color = ink))
            drawText(l, topLeft = Offset(w / 2 + i * w / 11 - l.size.width / 2, h * 0.8f - l.size.height / 2))
        }
        if (cents != null) {
            val x = w / 2 + (cents.coerceIn(-50.0, 50.0) / 10).toFloat() * w / 11
            val color = if (abs(cents) < 5) Palette.green else if (abs(cents) < 15) Palette.yellow else Palette.red
            val nh = h * 0.65f
            drawRoundRect(color, Offset(x - 3.dp.toPx(), h * 0.3f - nh / 2), Size(6.dp.toPx(), nh), CornerRadius(3.dp.toPx()))
        }
    }
}

// Tone generator

@Composable
fun ToneGeneratorTool(onBack: () -> Unit) {
    val engine = remember { ToneEngine() }
    DisposableEffect(Unit) { onDispose { engine.release() } }
    var waveform by remember { mutableStateOf(Waveform.SINE) }
    var frequency by remember { mutableDoubleStateOf(440.0) }
    var amplitude by remember { mutableDoubleStateOf(0.5) }
    var sweepOn by remember { mutableStateOf(false) }
    var sweepStart by remember { mutableDoubleStateOf(20.0) }
    var sweepEnd by remember { mutableDoubleStateOf(20_000.0) }
    var sweepDuration by remember { mutableDoubleStateOf(10.0) }
    var logarithmic by remember { mutableStateOf(true) }
    var shown by remember { mutableDoubleStateOf(440.0) }

    LaunchedEffect(waveform) { engine.waveform = waveform }
    LaunchedEffect(frequency) { engine.frequency = frequency }
    LaunchedEffect(amplitude) { engine.amplitude = amplitude }
    LaunchedEffect(sweepOn, sweepStart, sweepEnd, sweepDuration, logarithmic) {
        engine.sweep = if (sweepOn) Sweep(sweepStart, sweepEnd, sweepDuration, logarithmic) else null
    }
    // Follow the sweep while playing; stop when the app goes to the background.
    WhileStarted {
        try {
            while (true) {
                shown = if (engine.isPlaying) engine.currentFrequency else if (sweepOn) sweepStart else frequency
                delay(50)
            }
        } finally {
            engine.stop()
        }
    }
    fun setFrequency(f: Double) { frequency = f.coerceIn(20.0, 20_000.0) }

    ToolScaffold(ToolID.TONE_GENERATOR, onBack) {
        Card {
            BigReadout(
                if (shown >= 1000) (shown / 1000).fixed(if (shown >= 10_000) 1 else 2) else shown.fixed(if (shown < 100) 1 else 0),
                if (shown >= 1000) "kHz" else "Hz", caption = if (sweepOn) tr("Sweeping") else null,
            )
            if (!waveform.isNoise) {
                val note = MusicalNote(shown)
                Text("${note.fullName}  ${note.cents.signed(0)}¢", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            Button(
                onClick = { if (engine.isPlaying) engine.stop() else engine.play() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = if (engine.isPlaying) ButtonDefaults.buttonColors(containerColor = Palette.red) else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (engine.isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow, null)
                Text(" " + if (engine.isPlaying) tr("Stop") else tr("Play"))
            }
        }
        Card(tr("Waveform")) {
            Segmented(listOf(Waveform.SINE, Waveform.SQUARE, Waveform.TRIANGLE, Waveform.SAWTOOTH), waveform, ::waveformName) { waveform = it }
            Segmented(listOf(Waveform.WHITE_NOISE, Waveform.PINK_NOISE), waveform, ::waveformName) { waveform = it }
        }
        if (!waveform.isNoise) {
            Card(tr("Frequency")) {
                Slider(
                    log10(frequency).toFloat(), { setFrequency(round(10.0.pow(it.toDouble()) * 10) / 10) },
                    valueRange = log10(20f)..log10(20_000f), enabled = !sweepOn,
                )
                ButtonRow {
                    listOf(-10.0, -1.0, 1.0, 10.0).forEach { step ->
                        OutlinedButton(onClick = { setFrequency(frequency + step) }, enabled = !sweepOn) { Text(if (step > 0) "+${step.toInt()}" else "${step.toInt()}") }
                    }
                    OutlinedButton(onClick = { setFrequency(frequency * 2) }, enabled = !sweepOn) { Text("×2") }
                    OutlinedButton(onClick = { setFrequency(frequency / 2) }, enabled = !sweepOn) { Text("÷2") }
                }
                ButtonRow {
                    listOf(100.0, 261.63, 440.0, 1000.0, 4000.0, 10_000.0).forEach { f ->
                        OutlinedButton(onClick = { setFrequency(f) }, enabled = !sweepOn) { Text(if (f >= 1000) "${(f / 1000).toInt()} kHz" else "${f.toInt()} Hz") }
                    }
                }
                LabeledSwitch(tr("Sweep"), sweepOn) { sweepOn = it }
                if (sweepOn) {
                    FrequencyField(tr("From"), sweepStart) { sweepStart = it }
                    FrequencyField(tr("To"), sweepEnd) { sweepEnd = it }
                    Stepper(tr("Duration"), "${sweepDuration.fixed(0)} s", { sweepDuration = max(1.0, sweepDuration - 1) }, { sweepDuration = min(120.0, sweepDuration + 1) })
                    LabeledSwitch(tr("Logarithmic"), logarithmic) { logarithmic = it }
                }
            }
        }
        Card(tr("Volume")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.VolumeDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(amplitude.toFloat(), { amplitude = it.toDouble() }, Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Caption(tr("Start quietly. Loud high tones can damage hearing and speakers."))
        }
    }
}

private fun waveformName(w: Waveform) = when (w) {
    Waveform.SINE -> tr("Sine")
    Waveform.SQUARE -> tr("Square")
    Waveform.TRIANGLE -> tr("Triangle")
    Waveform.SAWTOOTH -> tr("Sawtooth")
    Waveform.WHITE_NOISE -> tr("White noise")
    Waveform.PINK_NOISE -> tr("Pink noise")
}

@Composable
private fun FrequencyField(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(value.fixed(if (value % 1.0 == 0.0) 0 else 1)) }
    OutlinedTextField(
        text,
        { new ->
            text = new
            new.replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..20_000.0 }?.let(onChange)
        },
        label = { Text(label) }, suffix = { Text("Hz") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
    )
}

// Acoustic stopwatch

class AcousticStopwatchModel {
    enum class Phase { ARMED, RUNNING, STOPPED }

    var state by mutableStateOf(AudioState.STARTING)
    var phase by mutableStateOf(Phase.ARMED)
        private set
    /** Trigger level in dBFS. */
    var threshold by mutableDoubleStateOf(-12.0)
        private set
    /** Seconds after a sound during which it can't trigger again. */
    var holdoff by mutableDoubleStateOf(0.05)
        private set
    var inputLevel by mutableDoubleStateOf(-160.0)
        private set
    var interval by mutableStateOf<Double?>(null)
        private set
    var running by mutableDoubleStateOf(0.0)
        private set
    val results = mutableStateListOf<Double>()
    private var detector: OnsetDetector? = null
    private var startSample: Long? = null

    fun changeThreshold(db: Double) { threshold = db; detector?.threshold = 10.0.pow(db / 20).toFloat() }
    fun changeHoldoff(s: Double) { holdoff = s; detector?.holdoff = s }

    fun process(samples: FloatArray, rate: Double) {
        val d = detector?.takeIf { it.sampleRate == rate } ?: OnsetDetector(rate, 10.0.pow(threshold / 20).toFloat(), holdoff).also { detector = it }
        inputLevel = decibels(samples.maxOfOrNull { abs(it) } ?: 0f).toDouble()
        for (onset in d.process(samples)) {
            when (phase) {
                Phase.ARMED -> {
                    startSample = onset
                    phase = Phase.RUNNING
                }
                Phase.RUNNING -> startSample?.let { start ->
                    val dt = (onset - start) / rate
                    interval = dt
                    results.add(0, dt)
                    phase = Phase.STOPPED
                }
                Phase.STOPPED -> {}
            }
        }
        if (phase == Phase.RUNNING) startSample?.let { running = (d.sampleIndex - it) / rate }
    }

    fun rearm() {
        phase = Phase.ARMED
        startSample = null
        running = 0.0
    }

    val shown: Double? get() = if (phase == Phase.RUNNING) running else interval
}

@Composable
fun AcousticStopwatchTool(onBack: () -> Unit) {
    val model = remember { AcousticStopwatchModel() }
    var distance by remember { mutableDoubleStateOf(10.0) }
    var echo by remember { mutableStateOf(true) }
    ToolScaffold(ToolID.ACOUSTIC_STOPWATCH, onBack) {
        AudioTool(AudioScenario.CLAPS, { model.state = it }, model.state, model::process) {
            Card {
                BigReadout(
                    model.shown?.fixed(4) ?: "0.0000", "s",
                    caption = when (model.phase) {
                        AcousticStopwatchModel.Phase.ARMED -> tr("Armed: the first loud sound starts the clock")
                        AcousticStopwatchModel.Phase.RUNNING -> tr("Running: the next sound stops it")
                        AcousticStopwatchModel.Phase.STOPPED -> tr("Stopped")
                    },
                    tint = if (model.phase == AcousticStopwatchModel.Phase.RUNNING) Palette.orange else Color.Unspecified,
                )
                Button(onClick = model::rearm, enabled = model.phase != AcousticStopwatchModel.Phase.ARMED, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Refresh, null)
                    Text(" " + if (model.phase == AcousticStopwatchModel.Phase.ARMED) tr("Waiting for a sound…") else tr("Re-arm"))
                }
            }
            Card(tr("Trigger")) {
                LevelBar(model.inputLevel, model.threshold)
                Row {
                    Text(tr("Threshold"), Modifier.weight(1f))
                    Text("${model.threshold.fixed(0)} dBFS")
                }
                Slider(model.threshold.toFloat(), { model.changeThreshold(round(it.toDouble())) }, valueRange = -50f..-1f)
                Row {
                    Text(tr("Ignore after a sound"), Modifier.weight(1f))
                    Text("${(model.holdoff * 1000).fixed(0)} ms")
                }
                Slider(model.holdoff.toFloat(), { model.changeHoldoff(it.toDouble()) }, valueRange = 0.005f..0.5f)
            }
            model.interval?.let { t ->
                Card(tr("Speed of sound")) {
                    LabeledSwitch(tr("Echo from a wall (sound travels there and back)"), echo) { echo = it }
                    Stepper(
                        if (echo) tr("Distance to the wall") else tr("Distance between the sounds"), "${distance.fixed(1)} m",
                        { distance = max(1.0, distance - 0.5) }, { distance = min(500.0, distance + 0.5) },
                    )
                    val v = (if (echo) 2 * distance else distance) / t
                    val celsius = ((v / 331.3) * (v / 331.3) - 1) * 273.15
                    StatGrid(
                        2,
                        listOf(
                            Stat(tr("Speed"), v.fixed(1), "m/s"),
                            Stat(tr("Implied air temperature"), if (celsius in -60.0..80.0) celsius.fixed(1) else "—", "°C"),
                        ),
                    )
                }
            }
            if (model.results.isNotEmpty()) {
                Card(tr("Results")) {
                    model.results.take(10).forEachIndexed { i, r ->
                        Row {
                            Text("#${model.results.size - i}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            Text("${r.fixed(4)} s")
                        }
                    }
                    if (model.results.size > 1) {
                        HorizontalDivider()
                        Row {
                            Text(tr("Average"), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("${Statistics.mean(model.results).fixed(4)} s ± ${Statistics.standardDeviation(model.results).fixed(4)}", fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { model.results.clear() }) { Text(tr("Clear"), color = Palette.red) }
                }
            }
        }
    }
}

/** Input level with a threshold marker, −60…0 dBFS. */
@Composable
fun LevelBar(level: Double, threshold: Double) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        fun x(db: Double) = ((db + 60) / 60).coerceIn(0.0, 1.0).toFloat() * size.width
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(if (level >= threshold) Palette.orange else Palette.green, size = Size(x(level), size.height), cornerRadius = CornerRadius(size.height / 2))
        drawRect(Palette.red, Offset(x(threshold) - 1, 0f), Size(2f, size.height))
    }
}
