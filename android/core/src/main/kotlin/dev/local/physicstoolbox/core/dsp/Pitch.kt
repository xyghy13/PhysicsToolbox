package dev.local.physicstoolbox.core.dsp

import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class PitchEstimate(
    val frequency: Double,
    /** 0...1, how periodic the frame is (1 - the YIN dip depth). */
    val clarity: Double,
)

/** YIN fundamental frequency estimator (de Cheveigné & Kawahara, 2002). */
class PitchDetector(
    val sampleRate: Double,
    val minFrequency: Double = 50.0,
    val maxFrequency: Double = 2000.0,
    val threshold: Double = 0.15,
) {
    private var fft: Fft? = null

    /** Frame length that covers the lowest frequency with room to spare. */
    val preferredFrameLength: Int
        get() {
            val tauMax = (sampleRate / minFrequency).toInt()
            var n = 1024
            while (n < tauMax * 3) n *= 2
            return n
        }

    fun detect(x: FloatArray): PitchEstimate? {
        val tauMax = min((sampleRate / minFrequency).toInt(), x.size / 2)
        val tauMin = max(2, (sampleRate / maxFrequency).toInt())
        val w = x.size - tauMax
        if (tauMax <= tauMin + 2 || w <= 0) return null

        // r(τ) = Σ_{j<W} x[j]·x[j+τ], as a cross-correlation by FFT.
        var m = 1
        while (m < x.size) m *= 2
        val f = fft?.takeIf { it.n == m } ?: Fft(m).also { fft = it }
        val aRe = DoubleArray(m)
        val aIm = DoubleArray(m)
        val bRe = DoubleArray(m)
        val bIm = DoubleArray(m)
        for (i in 0 until w) aRe[i] = x[i].toDouble()
        for (i in x.indices) bRe[i] = x[i].toDouble()
        f.transform(aRe, aIm)
        f.transform(bRe, bIm)
        for (k in 0 until m) {
            // conj(A)·B
            val re = aRe[k] * bRe[k] + aIm[k] * bIm[k]
            val im = aRe[k] * bIm[k] - aIm[k] * bRe[k]
            aRe[k] = re
            aIm[k] = im
        }
        f.transform(aRe, aIm, inverse = true)
        val r = DoubleArray(tauMax + 1) { aRe[it] / m }

        // Prefix sums of x² for the energy terms.
        val prefix = DoubleArray(x.size + 1)
        for (i in x.indices) prefix[i + 1] = prefix[i] + x[i].toDouble() * x[i]
        val e0 = prefix[w]
        if (e0 <= 1e-12) return null

        // Cumulative mean normalized difference d'(τ).
        val cmnd = DoubleArray(tauMax + 1) { 1.0 }
        var running = 0.0
        for (tau in 1..tauMax) {
            val et = prefix[tau + w] - prefix[tau]
            val d = max(e0 + et - 2 * r[tau], 0.0)
            running += d
            cmnd[tau] = if (running > 0) d * tau / running else 1.0
        }

        var tau = tauMin
        var found: Int? = null
        while (tau < tauMax) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 < tauMax && cmnd[tau + 1] < cmnd[tau]) tau++
                found = tau
                break
            }
            tau++
        }
        val best = found ?: return null
        if (best <= 1 || best >= tauMax) return null

        // Parabolic interpolation around the dip.
        val a = cmnd[best - 1]
        val b = cmnd[best]
        val c = cmnd[best + 1]
        val denominator = a - 2 * b + c
        val shift = if (denominator != 0.0) 0.5 * (a - c) / denominator else 0.0
        val refined = best + shift.coerceIn(-1.0, 1.0)
        return PitchEstimate(sampleRate / refined, (1 - b).coerceIn(0.0, 1.0))
    }
}

/** The equal-tempered note nearest to a frequency. */
class MusicalNote(frequency: Double, a4: Double = 440.0) {
    /** MIDI note number (A4 = 69). */
    val midi: Int
    /** Offset of the measured frequency from the note, in cents (-50...50). */
    val cents: Double

    init {
        val exact = 69 + 12 * ln(frequency / a4) / ln(2.0)
        val nearest = Math.rint(exact)
        midi = nearest.roundToInt()
        cents = (exact - nearest) * 100
    }

    val name: String get() = NAMES[((midi % 12) + 12) % 12]
    val octave: Int get() = floor(midi / 12.0).toInt() - 1
    val fullName: String get() = "$name$octave"

    companion object {
        val NAMES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

        fun frequency(midi: Int, a4: Double = 440.0): Double = a4 * 2.0.pow((midi - 69) / 12.0)
    }
}
