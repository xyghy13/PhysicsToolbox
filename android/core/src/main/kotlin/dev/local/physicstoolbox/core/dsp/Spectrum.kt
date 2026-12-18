package dev.local.physicstoolbox.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place iterative radix-2 complex FFT. `n` must be a power of two. */
class Fft(val n: Int) {
    private val levels: Int
    private val cosTable = DoubleArray(n / 2)
    private val sinTable = DoubleArray(n / 2)
    private val reverse = IntArray(n)

    init {
        require(n >= 2 && n and (n - 1) == 0) { "FFT size must be a power of two" }
        levels = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n / 2) {
            cosTable[i] = cos(2 * PI * i / n)
            sinTable[i] = sin(2 * PI * i / n)
        }
        for (i in 0 until n) reverse[i] = Integer.reverse(i) ushr (32 - levels)
    }

    /** Forward transform (e^-iωt) when [inverse] is false. The inverse is not scaled by 1/n. */
    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        for (i in 0 until n) {
            val j = reverse[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val c = cosTable[k]
                    val s = sign * sinTable[k]
                    val l = j + half
                    val tre = re[l] * c - im[l] * s
                    val tim = re[l] * s + im[l] * c
                    re[l] = re[j] - tre
                    im[l] = im[j] - tim
                    re[j] += tre
                    im[j] += tim
                    k += step
                }
                i += size
            }
            size *= 2
        }
    }
}

/**
 * Real-input FFT of a fixed power-of-two size, with a Hann window.
 *
 * [amplitudes] is scaled so that a sine of amplitude A centred on a bin reads A in that bin.
 */
class SpectrumAnalyzer(val size: Int) {
    private val fft = Fft(size)
    private val window = DoubleArray(size) { 0.5 * (1 - cos(2 * PI * it / size)) }
    private val re = DoubleArray(size)
    private val im = DoubleArray(size)

    init {
        require(size >= 16 && size and (size - 1) == 0) { "FFT size must be a power of two" }
    }

    /** Number of bins returned by [amplitudes] (DC up to just below Nyquist). */
    val binCount: Int get() = size / 2

    fun frequency(ofBin: Double, sampleRate: Double): Double = ofBin * sampleRate / size

    /** Amplitude spectrum of the last [size] samples. Fewer samples are zero-padded at the front. */
    fun amplitudes(samples: FloatArray): FloatArray {
        val offset = size - samples.size
        for (i in 0 until size) {
            val s = if (offset >= 0) (if (i < offset) 0f else samples[i - offset]) else samples[i - offset]
            re[i] = s * window[i]
            im[i] = 0.0
        }
        fft.transform(re, im)
        val half = size / 2
        val out = FloatArray(half)
        // The Hann window halves a sine's peak; a one-sided spectrum doubles it: 4/N overall.
        val scale = 4.0 / size
        for (k in 1 until half) out[k] = (sqrt(re[k] * re[k] + im[k] * im[k]) * scale).toFloat()
        out[0] = (abs(re[0]) * 2.0 / size).toFloat()
        return out
    }

    fun amplitudes(samples: DoubleArray): FloatArray = amplitudes(FloatArray(samples.size) { samples[it].toFloat() })

    companion object {
        /** The strongest bin at or above [minBin], refined between bins with Gaussian interpolation. */
        fun peak(amplitudes: FloatArray, minBin: Int = 1, maxBin: Int? = null): Peak? {
            val upper = minOf(maxBin ?: (amplitudes.size - 1), amplitudes.size - 1)
            if (upper <= minBin) return null
            var best = minBin
            for (k in minBin..upper) if (amplitudes[k] > amplitudes[best]) best = k
            if (amplitudes[best] <= 0f) return null
            if (best <= 0 || best >= amplitudes.size - 1) return Peak(best.toDouble(), amplitudes[best])
            val la = ln(max(amplitudes[best - 1].toDouble(), 1e-12))
            val lb = ln(max(amplitudes[best].toDouble(), 1e-12))
            val lc = ln(max(amplitudes[best + 1].toDouble(), 1e-12))
            val denominator = la - 2 * lb + lc
            if (denominator >= 0) return Peak(best.toDouble(), amplitudes[best])
            val delta = 0.5 * (la - lc) / denominator
            val peakLog = lb - 0.25 * (la - lc) * delta
            return Peak(best + delta, exp(peakLog).toFloat())
        }
    }

    data class Peak(val bin: Double, val amplitude: Float)
}

/** Decibels of a linear amplitude, floored so silence doesn't give -infinity. */
fun decibels(amplitude: Float, floor: Float = -160f): Float =
    if (amplitude > 0f) max(20f * log10(amplitude), floor) else floor

fun decibels(amplitude: Double, floor: Double = -160.0): Double =
    if (amplitude > 0) max(20 * log10(amplitude), floor) else floor
