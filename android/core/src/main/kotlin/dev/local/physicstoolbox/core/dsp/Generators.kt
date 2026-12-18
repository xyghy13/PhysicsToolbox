package dev.local.physicstoolbox.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

enum class Waveform {
    SINE, SQUARE, TRIANGLE, SAWTOOTH, WHITE_NOISE, PINK_NOISE;

    val isNoise: Boolean get() = this == WHITE_NOISE || this == PINK_NOISE
}

data class Sweep(
    val startFrequency: Double,
    val endFrequency: Double,
    val duration: Double,
    val logarithmic: Boolean = true,
    val repeats: Boolean = true,
) {
    fun frequency(t: Double): Double {
        val p = if (duration > 0) (if (repeats) t % duration else min(t, duration)) / duration else 1.0
        if (logarithmic && startFrequency > 0 && endFrequency > 0) {
            return startFrequency * (endFrequency / startFrequency).pow(p)
        }
        return startFrequency + (endFrequency - startFrequency) * p
    }
}

/**
 * Audio signal generator used by the tone generator (on the audio thread) and by the simulated
 * microphone. Band-limited square and sawtooth (PolyBLEP). Not thread-safe: guard it with a lock.
 */
class SignalGenerator(
    var waveform: Waveform = Waveform.SINE,
    var frequency: Double = 440.0,
    /** Peak amplitude, 0...1. */
    var amplitude: Double = 0.5,
    var sweep: Sweep? = null,
) {
    private var phase = 0.0
    private var elapsed = 0.0
    private var rng = 0x9E3779B97F4A7C15uL
    private val pink = DoubleArray(7)

    /** The frequency being produced right now (follows the sweep). */
    val currentFrequency: Double get() = sweep?.frequency(elapsed) ?: frequency

    fun restartSweep() {
        elapsed = 0.0
    }

    fun render(count: Int, sampleRate: Double): FloatArray {
        val out = FloatArray(count)
        render(out, 0, count, sampleRate)
        return out
    }

    fun render(buffer: FloatArray, offset: Int, count: Int, sampleRate: Double) {
        val dt = 1 / sampleRate
        for (i in offset until offset + count) {
            val f = sweep?.frequency(elapsed) ?: frequency
            val inc = min(f * dt, 0.5)
            val value = when (waveform) {
                Waveform.SINE -> sin(2 * PI * phase)
                Waveform.SQUARE -> {
                    var v = if (phase < 0.5) 1.0 else -1.0
                    v += polyBLEP(phase, inc)
                    v -= polyBLEP((phase + 0.5) % 1.0, inc)
                    v
                }
                Waveform.TRIANGLE -> if (phase < 0.5) 4 * phase - 1 else 3 - 4 * phase
                Waveform.SAWTOOTH -> 2 * phase - 1 - polyBLEP(phase, inc)
                Waveform.WHITE_NOISE -> nextRandom()
                Waveform.PINK_NOISE -> nextPink()
            }
            buffer[i] = (value * amplitude).toFloat()
            phase += inc
            if (phase >= 1) phase -= 1
            elapsed += dt
        }
    }

    private fun nextRandom(): Double {
        // xorshift64*, uniform in -1...1
        rng = rng xor (rng shr 12)
        rng = rng xor (rng shl 25)
        rng = rng xor (rng shr 27)
        val v = rng * 2685821657736338717uL
        return (v shr 11).toDouble() / (1L shl 53).toDouble() * 2 - 1
    }

    private fun nextPink(): Double {
        // Paul Kellet's refined pink noise filter.
        val white = nextRandom()
        pink[0] = 0.99886 * pink[0] + white * 0.0555179
        pink[1] = 0.99332 * pink[1] + white * 0.0750759
        pink[2] = 0.96900 * pink[2] + white * 0.1538520
        pink[3] = 0.86650 * pink[3] + white * 0.3104856
        pink[4] = 0.55000 * pink[4] + white * 0.5329522
        pink[5] = -0.7616 * pink[5] - white * 0.0168980
        val out = pink[0] + pink[1] + pink[2] + pink[3] + pink[4] + pink[5] + pink[6] + white * 0.5362
        pink[6] = white * 0.115926
        return (out * 0.11).coerceIn(-1.0, 1.0)
    }

    companion object {
        fun polyBLEP(t: Double, dt: Double): Double {
            if (dt <= 0) return 0.0
            if (t < dt) {
                val x = t / dt
                return x + x - x * x - 1
            } else if (t > 1 - dt) {
                val x = (t - 1) / dt
                return x * x + x + x + 1
            }
            return 0.0
        }
    }
}

/**
 * Finds sudden sounds (claps, clicks, impacts) for the acoustic stopwatch: the first sample whose
 * amplitude reaches the threshold, then nothing for [holdoff] seconds. Sample-accurate.
 */
class OnsetDetector(
    val sampleRate: Double,
    /** Linear amplitude, 0...1 of full scale. */
    var threshold: Float = 0.3f,
    /** Seconds after an onset during which new onsets are ignored (the sound's own tail). */
    var holdoff: Double = 0.1,
) {
    /** Index of the next sample to be processed, counted from the first sample ever passed in. */
    var sampleIndex = 0L
        private set
    private var lastOnset: Long? = null

    /** Processes the next block and returns the absolute sample indices of any onsets in it. */
    fun process(samples: FloatArray): List<Long> {
        val onsets = mutableListOf<Long>()
        val hold = (holdoff * sampleRate).toLong()
        for (i in samples.indices) {
            if (abs(samples[i]) < threshold) continue
            val index = sampleIndex + i
            val last = lastOnset
            if (last != null && index - last < hold) continue
            lastOnset = index
            onsets.add(index)
        }
        sampleIndex += samples.size
        return onsets
    }

    fun time(ofSample: Long): Double = ofSample / sampleRate

    fun reset() {
        lastOnset = null
    }
}

/** Oscilloscope trigger. */
object ScopeTrigger {
    /** First index i in [from, until) where the signal crosses [level] going up (x[i-1] < level ≤ x[i]). */
    fun risingEdge(x: FloatArray, level: Float, from: Int = 1, until: Int = x.size): Int? {
        val lower = maxOf(1, from)
        val upper = minOf(x.size, until)
        for (i in lower until upper) if (x[i - 1] < level && x[i] >= level) return i
        return null
    }
}
