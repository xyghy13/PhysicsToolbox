package dev.local.physicstoolbox.core.signal

import dev.local.physicstoolbox.core.dsp.SpectrumAnalyzer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

object Statistics {
    fun mean(x: DoubleArray): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size
    fun mean(x: List<Double>): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size

    fun standardDeviation(x: DoubleArray): Double {
        if (x.size <= 1) return 0.0
        val m = mean(x)
        var s = 0.0
        for (v in x) s += (v - m) * (v - m)
        return sqrt(s / (x.size - 1))
    }

    fun standardDeviation(x: List<Double>): Double = standardDeviation(x.toDoubleArray())

    fun rms(x: DoubleArray): Double {
        if (x.isEmpty()) return 0.0
        var s = 0.0
        for (v in x) s += v * v
        return sqrt(s / x.size)
    }

    data class LinearFit(val slope: Double, val intercept: Double, val r2: Double) {
        operator fun invoke(x: Double) = intercept + slope * x
    }

    fun linearFit(x: DoubleArray, y: DoubleArray): LinearFit? {
        val n = minOf(x.size, y.size)
        if (n < 2) return null
        val mx = x.take(n).average()
        val my = y.take(n).average()
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (i in 0 until n) {
            val dx = x[i] - mx
            val dy = y[i] - my
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        if (sxx <= 0) return null
        val slope = sxy / sxx
        val r2 = if (syy > 0) (sxy * sxy) / (sxx * syy) else 1.0
        return LinearFit(slope, my - slope * mx, r2)
    }

    /** Least-squares y = c0 + c1·x + c2·x². */
    data class QuadraticFit(val c0: Double, val c1: Double, val c2: Double, val r2: Double) {
        operator fun invoke(x: Double) = c0 + c1 * x + c2 * x * x
    }

    fun quadraticFit(x: DoubleArray, y: DoubleArray): QuadraticFit? {
        val n = minOf(x.size, y.size)
        if (n < 3) return null
        // Centre x for conditioning, then shift the coefficients back.
        val xm = x.take(n).average()
        val s = DoubleArray(5)
        val t = DoubleArray(3)
        for (i in 0 until n) {
            val u = x[i] - xm
            var p = 1.0
            for (k in 0 until 5) {
                s[k] += p
                if (k < 3) t[k] += y[i] * p
                p *= u
            }
        }
        val m = arrayOf(doubleArrayOf(s[0], s[1], s[2]), doubleArrayOf(s[1], s[2], s[3]), doubleArrayOf(s[2], s[3], s[4]))
        val b = solve3x3(m, t) ?: return null
        val c2 = b[2]
        val c1 = b[1] - 2 * b[2] * xm
        val c0 = b[0] - b[1] * xm + b[2] * xm * xm
        val my = y.take(n).average()
        var ssRes = 0.0
        var ssTot = 0.0
        for (i in 0 until n) {
            val u = x[i] - xm
            val fitted = b[0] + b[1] * u + b[2] * u * u
            ssRes += (y[i] - fitted) * (y[i] - fitted)
            ssTot += (y[i] - my) * (y[i] - my)
        }
        return QuadraticFit(c0, c1, c2, if (ssTot > 0) 1 - ssRes / ssTot else 1.0)
    }

    private fun solve3x3(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        fun det(m: Array<DoubleArray>) =
            m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) -
                m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
                m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
        val d = det(a)
        if (abs(d) <= 1e-300) return null
        return DoubleArray(3) { col ->
            val m = Array(3) { a[it].copyOf() }
            for (row in 0 until 3) m[row][col] = b[row]
            det(m) / d
        }
    }
}

/** One-pole low-pass filter (exponential smoothing). */
class LowPassFilter(timeConstant: Double, sampleInterval: Double) {
    var alpha: Double = if (timeConstant > 0) 1 - exp(-sampleInterval / timeConstant) else 1.0
    var value: Double? = null
        private set

    operator fun invoke(x: Double): Double {
        val v = value
        val next = if (v == null) x else v + alpha * (x - v)
        value = next
        return next
    }

    fun reset() {
        value = null
    }
}

/** Low-pass for 3-axis vectors. */
class VectorLowPassFilter(timeConstant: Double, sampleInterval: Double) {
    var alpha: Double = if (timeConstant > 0) 1 - exp(-sampleInterval / timeConstant) else 1.0
    var value: Vec3? = null
        private set

    operator fun invoke(x: Vec3): Vec3 {
        val v = value
        val next = if (v == null) x else v + (x - v) * alpha
        value = next
        return next
    }

    fun reset() {
        value = null
    }
}

/** Smooths an angle in degrees, handling the wrap at 360°. */
class AngleLowPassFilter(timeConstant: Double, sampleInterval: Double) {
    private val x = LowPassFilter(timeConstant, sampleInterval)
    private val y = LowPassFilter(timeConstant, sampleInterval)

    operator fun invoke(degrees: Double): Double {
        val r = degrees * PI / 180
        val sx = x(cos(r))
        val sy = y(sin(r))
        var d = atan2(sy, sx) * 180 / PI
        if (d < 0) d += 360
        return d
    }
}

/** Fixed-capacity buffer of doubles that keeps the most recent values. */
class DoubleRing(val capacity: Int) {
    private val storage = DoubleArray(capacity)
    private var head = 0 // index of the oldest element once full
    var count = 0
        private set

    init {
        require(capacity > 0)
    }

    val isEmpty: Boolean get() = count == 0

    fun append(value: Double) {
        if (count < capacity) {
            storage[count++] = value
        } else {
            storage[head] = value
            head = (head + 1) % capacity
        }
    }

    fun clear() {
        count = 0
        head = 0
    }

    /** The newest [n] values, oldest first. */
    fun suffix(n: Int): DoubleArray {
        val k = minOf(n, count)
        val out = DoubleArray(k)
        val start = count - k
        for (i in 0 until k) out[i] = get(start + i)
        return out
    }

    fun toArray(): DoubleArray = suffix(count)

    /** Element [i], counted from the oldest. */
    operator fun get(i: Int): Double = if (count < capacity) storage[i] else storage[(head + i) % capacity]

    val last: Double? get() = if (count == 0) null else get(count - 1)
}

/** Fixed-capacity buffer that keeps the most recent elements. */
class RingBuffer<T>(val capacity: Int) : Iterable<T> {
    private val storage = ArrayList<T>(capacity)
    private var head = 0

    init {
        require(capacity > 0)
    }

    val count: Int get() = storage.size
    val isEmpty: Boolean get() = storage.isEmpty()

    fun append(element: T) {
        if (storage.size < capacity) storage.add(element) else {
            storage[head] = element
            head = (head + 1) % capacity
        }
    }

    fun appendAll(elements: Iterable<T>) = elements.forEach { append(it) }

    fun clear() {
        storage.clear()
        head = 0
    }

    /** Elements from oldest to newest. */
    val elements: List<T>
        get() = if (storage.size < capacity || head == 0) storage.toList() else storage.subList(head, storage.size) + storage.subList(0, head)

    fun suffix(n: Int): List<T> = elements.takeLast(n)

    val first: T? get() = if (storage.isEmpty()) null else if (storage.size < capacity) storage.first() else storage[head]
    val last: T? get() = if (storage.isEmpty()) null else if (storage.size < capacity) storage.last() else storage[(head + capacity - 1) % capacity]

    override fun iterator(): Iterator<T> = elements.iterator()
}

/**
 * Turns irregularly timed sensor readings into samples on an exact grid (t0 + k/rate) by linear
 * interpolation. Android delivers sensor events at roughly, not exactly, the requested rate;
 * period and spectrum estimates need the exact spacing.
 */
class UniformResampler(val rate: Double) {
    private val dt = 1 / rate
    private var lastTime: Double? = null
    private var lastValue = 0.0
    private var nextTime = 0.0

    /** Feeds one reading; returns the grid samples that fall between the previous reading and this one. */
    fun add(time: Double, value: Double): DoubleArray {
        val t0 = lastTime
        if (t0 == null) {
            lastTime = time
            lastValue = value
            nextTime = time
            return doubleArrayOf()
        }
        if (time <= t0) return doubleArrayOf()
        // A long gap (sensor paused): restart the grid instead of inventing a ramp.
        if (time - t0 > 0.5) {
            lastTime = time
            lastValue = value
            nextTime = time
            return doubleArrayOf()
        }
        val out = ArrayList<Double>(4)
        while (nextTime <= time) {
            val f = (nextTime - t0) / (time - t0)
            out.add(lastValue + (value - lastValue) * f)
            nextTime += dt
        }
        lastTime = time
        lastValue = value
        return out.toDoubleArray()
    }

    fun reset() {
        lastTime = null
    }
}

data class PeriodEstimate(
    /** Seconds. */
    val period: Double,
    /** Number of whole cycles the estimate is based on. */
    val cycles: Int,
    /** Relative spread of the individual cycle lengths (0 = perfectly regular). */
    val jitter: Double,
) {
    val frequency: Double get() = 1 / period
}

/** Period of an oscillation sampled at a fixed interval (pendulum, spring, rotation). */
object PeriodEstimator {
    /**
     * Mean time between upward zero crossings, with linear interpolation between samples and
     * hysteresis against noise. The signal's mean is removed first.
     */
    fun zeroCrossings(x: DoubleArray, dt: Double, hysteresis: Double? = null): PeriodEstimate? {
        if (x.size <= 4) return null
        val m = Statistics.mean(x)
        val y = DoubleArray(x.size) { x[it] - m }
        val h = hysteresis ?: (0.2 * Statistics.rms(y))
        if (h <= 0) return null
        val crossings = mutableListOf<Double>()
        var armed = false // true once the signal has been below -h
        for (i in 1 until y.size) {
            if (y[i] < -h) armed = true
            if (armed && y[i - 1] < 0 && y[i] >= 0) {
                // Confirm the crossing goes on above +h before the next dip.
                var j = i
                var confirmed = false
                while (j < y.size && y[j] > -h) {
                    if (y[j] > h) {
                        confirmed = true
                        break
                    }
                    j++
                }
                if (!confirmed) continue
                val fraction = y[i - 1] / (y[i - 1] - y[i])
                crossings.add((i - 1 + fraction) * dt)
                armed = false
            }
        }
        if (crossings.size < 2) return null
        val intervals = DoubleArray(crossings.size - 1) { crossings[it + 1] - crossings[it] }
        val period = (crossings.last() - crossings.first()) / (crossings.size - 1)
        val jitter = if (intervals.size > 1) Statistics.standardDeviation(intervals) / period else 0.0
        return PeriodEstimate(period, crossings.size - 1, jitter)
    }

    /**
     * Period from the first strong peak of the (unbiased) autocorrelation, refined with parabolic
     * interpolation. Works on noisier signals than zero crossings.
     */
    fun autocorrelation(x: DoubleArray, dt: Double, minPeriod: Double, maxPeriod: Double): PeriodEstimate? {
        val n = x.size
        val minLag = maxOf(1, (minPeriod / dt).toInt())
        val maxLag = minOf(n / 2, (maxPeriod / dt).toInt() + 1)
        if (maxLag <= minLag + 2) return null
        val m = Statistics.mean(x)
        val y = DoubleArray(n) { x[it] - m }
        val r = DoubleArray(maxLag + 2)
        for (lag in 0..maxLag + 1) {
            var s = 0.0
            for (i in 0 until n - lag) s += y[i] * y[i + lag]
            r[lag] = s / (n - lag)
        }
        if (r[0] <= 0) return null
        // Skip the central lobe: start after r first drops below zero.
        var start = minLag
        while (start < maxLag && r[start] > 0) start++
        if (start >= maxLag) return null
        var globalMax = 0.0
        for (k in start..maxLag) globalMax = maxOf(globalMax, r[k])
        if (globalMax <= 0.2 * r[0]) return null
        var best: Int? = null
        for (k in start + 1 until maxLag) {
            if (r[k] >= r[k - 1] && r[k] >= r[k + 1] && r[k] >= 0.8 * globalMax) {
                best = k
                break
            }
        }
        val k = best ?: return null
        val a = r[k - 1]
        val b = r[k]
        val c = r[k + 1]
        val denominator = a - 2 * b + c
        val shift = if (denominator != 0.0) 0.5 * (a - c) / denominator else 0.0
        val period = (k + shift) * dt
        return PeriodEstimate(period, (n * dt / period).toInt(), 0.0)
    }

    data class Dominant(val frequency: Double, val amplitude: Double)

    /** Dominant frequency of a signal by FFT (for vibration), with the mean removed. */
    fun dominantFrequency(x: DoubleArray, sampleRate: Double, minFrequency: Double = 0.5): Dominant? {
        if (x.size < 16) return null
        var size = 16
        while (size * 2 <= x.size) size *= 2
        val tail = x.copyOfRange(x.size - size, x.size)
        val m = Statistics.mean(tail)
        val samples = FloatArray(size) { (tail[it] - m).toFloat() }
        val analyzer = SpectrumAnalyzer(size)
        val amplitudes = analyzer.amplitudes(samples)
        val minBin = maxOf(1, (minFrequency * size / sampleRate).toInt())
        val peak = SpectrumAnalyzer.peak(amplitudes, minBin) ?: return null
        return Dominant(analyzer.frequency(peak.bin, sampleRate), peak.amplitude.toDouble())
    }
}
