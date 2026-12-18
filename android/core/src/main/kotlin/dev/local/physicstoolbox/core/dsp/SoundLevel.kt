package dev.local.physicstoolbox.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Sound level meter frequency weightings (IEC 61672-1). */
enum class FrequencyWeighting(val label: String) {
    A("A"), C("C"), Z("Z");

    /** The ideal (analog) weighting gain in dB at frequency [f]. */
    fun gain(f: Double): Double {
        if (this == Z) return 0.0
        val f2 = f * f
        val c1 = F1 * F1
        val c2 = F2 * F2
        val c3 = F3 * F3
        val c4 = F4 * F4
        return when (this) {
            A -> 20 * log10(c4 * f2 * f2 / ((f2 + c1) * sqrt((f2 + c2) * (f2 + c3)) * (f2 + c4))) + 2.0
            C -> 20 * log10(c4 * f2 / ((f2 + c1) * (f2 + c4))) + 0.062
            Z -> 0.0
        }
    }

    companion object {
        // Pole frequencies of the IEC 61672 weighting curves, in Hz.
        const val F1 = 20.598997
        const val F2 = 107.65265
        const val F3 = 737.86223
        const val F4 = 12194.217
    }
}

/**
 * Digital version of a frequency weighting: the analog poles mapped with a pre-warped bilinear
 * transform into a cascade of biquads, normalized to the analog curve at 1 kHz.
 */
class WeightingFilter(val weighting: FrequencyWeighting, val sampleRate: Double) {
    /** Biquad sections as [b0, b1, b2, a1, a2]. */
    val sections: List<DoubleArray>
    private val state: Array<DoubleArray>

    init {
        val fs = sampleRate
        // Maps an analog pole at frequency f (Hz) to the z-plane, pre-warped so the pole stays at f.
        fun pole(f: Double): Double {
            val warped = tan(PI * min(f, fs * 0.49) / fs)
            return (1 - warped) / (1 + warped)
        }
        fun section(z0: Double, z1: Double, p0: Double, p1: Double) =
            doubleArrayOf(1.0, -(z0 + z1), z0 * z1, -(p0 + p1), p0 * p1)
        val p1 = pole(FrequencyWeighting.F1)
        val p2 = pole(FrequencyWeighting.F2)
        val p3 = pole(FrequencyWeighting.F3)
        val p4 = pole(FrequencyWeighting.F4)
        val list = when (weighting) {
            // Four zeros at s = 0 (z = 1); two at infinity (z = -1).
            FrequencyWeighting.A -> mutableListOf(
                section(1.0, 1.0, p1, p1),
                section(1.0, 1.0, p2, p3),
                section(-1.0, -1.0, p4, p4),
            )
            FrequencyWeighting.C -> mutableListOf(
                section(1.0, 1.0, p1, p1),
                section(-1.0, -1.0, p4, p4),
            )
            FrequencyWeighting.Z -> mutableListOf(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0))
        }
        val target = 10.0.pow(weighting.gain(1000.0) / 20)
        val k = target / magnitude(list, 1000.0, fs)
        list[0] = doubleArrayOf(list[0][0] * k, list[0][1] * k, list[0][2] * k, list[0][3], list[0][4])
        sections = list
        state = Array(list.size) { DoubleArray(2) }
    }

    /** Gain of the digital filter in dB at frequency [f]. */
    fun response(f: Double): Double = 20 * log10(magnitude(sections, f, sampleRate))

    /** Filters a block (transposed direct form II, double precision state). */
    fun process(samples: FloatArray): FloatArray {
        if (weighting == FrequencyWeighting.Z) return samples
        val out = FloatArray(samples.size)
        for (i in samples.indices) {
            var x = samples[i].toDouble()
            for (s in sections.indices) {
                val c = sections[s]
                val z = state[s]
                val y = c[0] * x + z[0]
                z[0] = c[1] * x - c[3] * y + z[1]
                z[1] = c[2] * x - c[4] * y
                x = y
            }
            out[i] = x.toFloat()
        }
        return out
    }

    companion object {
        fun magnitude(sections: List<DoubleArray>, f: Double, sampleRate: Double): Double {
            val w = 2 * PI * f / sampleRate
            var total = 1.0
            for (s in sections) {
                val numRe = s[0] + s[1] * cos(w) + s[2] * cos(2 * w)
                val numIm = -s[1] * sin(w) - s[2] * sin(2 * w)
                val denRe = 1 + s[3] * cos(w) + s[4] * cos(2 * w)
                val denIm = -s[3] * sin(w) - s[4] * sin(2 * w)
                total *= sqrt((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm))
            }
            return total
        }
    }
}

/** Exponential time weighting of a sound level meter. */
enum class TimeWeighting(val timeConstant: Double) { FAST(0.125), SLOW(1.0) }

/**
 * A sound level meter working in dB relative to full scale (dBFS, where a full-scale sine reads
 * -3.01 dB). The app adds a calibration offset to turn these into dB SPL.
 */
class SoundLevelMeter(
    val sampleRate: Double,
    weighting: FrequencyWeighting = FrequencyWeighting.A,
    var timeWeighting: TimeWeighting = TimeWeighting.FAST,
) {
    var weighting: FrequencyWeighting = weighting
        private set
    private var filter = WeightingFilter(weighting, sampleRate)
    private var meanSquare = 0.0
    private var hasStarted = false
    private var energySum = 0.0
    private var energyCount = 0.0
    private var maxMeanSquare = 0.0
    private var minMeanSquare = Double.POSITIVE_INFINITY
    private var samplesSeen = 0L
    var peak = 0f
        private set

    fun setWeighting(weighting: FrequencyWeighting) {
        if (weighting == this.weighting) return
        this.weighting = weighting
        filter = WeightingFilter(weighting, sampleRate)
        reset()
    }

    /** Clears Leq, max, min and peak (the running level keeps going). */
    fun reset() {
        energySum = 0.0
        energyCount = 0.0
        maxMeanSquare = 0.0
        minMeanSquare = Double.POSITIVE_INFINITY
        peak = 0f
        samplesSeen = 0
    }

    fun process(samples: FloatArray) {
        if (samples.isEmpty()) return
        val weighted = filter.process(samples)
        val alpha = 1 - exp(-1 / (timeWeighting.timeConstant * sampleRate))
        var ms = meanSquare
        if (!hasStarted) {
            ms = weighted.fold(0.0) { acc, x -> acc + x.toDouble() * x } / weighted.size
            hasStarted = true
        }
        var maxMS = maxMeanSquare
        var blockEnergy = 0.0
        var blockPeak = peak
        for (x in weighted) {
            val x2 = x.toDouble() * x
            blockEnergy += x2
            ms += alpha * (x2 - ms)
            if (ms > maxMS) maxMS = ms
            val ax = abs(x)
            if (ax > blockPeak) blockPeak = ax
        }
        meanSquare = ms
        maxMeanSquare = maxMS
        peak = blockPeak
        energySum += blockEnergy
        energyCount += weighted.size
        samplesSeen += weighted.size
        // Ignore the first time constant for the minimum, while the average settles.
        if (samplesSeen > timeWeighting.timeConstant * sampleRate) minMeanSquare = min(minMeanSquare, ms)
    }

    /** Current time-weighted level in dBFS. */
    val level: Double get() = dB(meanSquare)
    /** Equivalent continuous level since the last reset, in dBFS. */
    val leq: Double get() = if (energyCount > 0) dB(energySum / energyCount) else -160.0
    val maxLevel: Double get() = dB(maxMeanSquare)
    val minLevel: Double get() = if (minMeanSquare.isFinite()) dB(minMeanSquare) else level
    /** Peak sample amplitude (weighted) in dBFS, where full scale is 0 dB. */
    val peakLevel: Double get() = decibels(peak).toDouble()
    val duration: Double get() = energyCount / sampleRate

    companion object {
        fun dB(meanSquare: Double): Double = if (meanSquare > 0) max(10 * log10(meanSquare), -160.0) else -160.0
    }
}
