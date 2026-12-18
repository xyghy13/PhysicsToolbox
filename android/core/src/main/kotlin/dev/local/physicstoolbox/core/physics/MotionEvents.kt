package dev.local.physicstoolbox.core.physics

import dev.local.physicstoolbox.core.signal.Statistics
import dev.local.physicstoolbox.core.signal.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

data class FreeFallEvent(val start: Double, val end: Double) {
    val duration: Double get() = end - start
    val height: Double get() = Mechanics.fallHeight(duration)
    val impactSpeed: Double get() = Mechanics.impactSpeed(duration)
}

/** Detects a drop: the accelerometer reads close to 0 g while the phone is falling freely. */
class FreeFallDetector(
    /** Total acceleration (g) below which the phone counts as falling. */
    val threshold: Double = 0.3,
    /** Shortest fall reported, seconds (ignores brief dips while handling the phone). */
    val minimumDuration: Double = 0.08,
) {
    private var previousTime = 0.0
    private var previousValue = 0.0
    private var hasPrevious = false
    private var fallStart: Double? = null

    val isFalling: Boolean get() = fallStart != null

    /** Feed the accelerometer's total reading in g; returns an event when a fall ends. */
    fun process(time: Double, acceleration: Double): FreeFallEvent? {
        try {
            if (!hasPrevious) {
                if (acceleration < threshold) fallStart = time
                return null
            }
            // Linear interpolation of when the threshold was crossed between the two samples.
            fun crossing(): Double {
                val span = acceleration - previousValue
                if (span == 0.0) return time
                return previousTime + (threshold - previousValue) / span * (time - previousTime)
            }
            val start = fallStart
            if (start == null && previousValue >= threshold && acceleration < threshold) {
                fallStart = crossing()
            } else if (start != null && acceleration >= threshold) {
                fallStart = null
                val end = crossing()
                if (end - start >= minimumDuration) return FreeFallEvent(start, end)
            }
            return null
        } finally {
            previousTime = time
            previousValue = acceleration
            hasPrevious = true
        }
    }

    fun reset() {
        hasPrevious = false
        fallStart = null
    }
}

data class SlideEvent(
    /** Incline angle (radians) just before sliding started. */
    val angle: Double,
    /** Mean acceleration down the slope while sliding (m/s²), if the slide lasted long enough. */
    val acceleration: Double?,
    val duration: Double,
) {
    val staticFriction: Double get() = Mechanics.staticFriction(angle)
    val kineticFriction: Double? get() = acceleration?.let { Mechanics.kineticFriction(angle, it) }
}

/**
 * Friction lab: the phone lies on a board that is tilted slowly until the phone slides. Detects
 * the start of the slide from the acceleration down the slope, reports the angle just before it
 * (static friction) and the mean acceleration during it (kinetic friction).
 */
class SlideDetector(
    /** Down-slope acceleration (m/s²) that counts as sliding. */
    val trigger: Double = 0.25,
    /** How long the trigger must hold, seconds. */
    val confirmation: Double = 0.05,
) {
    private val history = ArrayDeque<Pair<Double, Double>>() // time, angle
    private var candidateStart: Double? = null
    private var slideStart: Pair<Double, Double>? = null // time, angle
    private val slideSamples = mutableListOf<Pair<Double, Double>>() // time, a

    val isSliding: Boolean get() = slideStart != null

    /** [angle] incline in radians; [acceleration] down the slope, m/s². */
    fun process(time: Double, angle: Double, acceleration: Double): SlideEvent? {
        val start = slideStart
        if (start != null) {
            slideSamples.add(time to acceleration)
            val elapsed = time - start.first
            // The slide ends at the stop (deceleration), or when it goes quiet, or after 3 s.
            val quiet = slideSamples.size >= 10 && slideSamples.takeLast(10).all { abs(it.second) < trigger * 0.5 }
            if (acceleration < -trigger || quiet || elapsed > 3) {
                slideStart = null
                return finish(start)
            }
            return null
        }
        history.addLast(time to angle)
        while (history.isNotEmpty() && time - history.first().first > 1.0) history.removeFirst()
        if (acceleration > trigger) {
            if (candidateStart == null) candidateStart = time
            val c = candidateStart!!
            if (time - c >= confirmation) {
                // Angle 0.1–0.3 s before the slide began: the board was still.
                val before = history.filter { it.first < c - 0.1 && it.first > c - 0.3 }.map { it.second }
                val angleAtStart = if (before.isEmpty()) (history.firstOrNull()?.second ?: angle) else Statistics.mean(before)
                slideStart = c to angleAtStart
                slideSamples.clear()
                candidateStart = null
            }
        } else {
            candidateStart = null
        }
        return null
    }

    private fun finish(start: Pair<Double, Double>): SlideEvent {
        // Skip the first 30 ms (static friction letting go) and samples after the stop.
        val usable = slideSamples.filter { it.first > start.first + 0.03 && it.second > -trigger }.map { it.second }
        val acceleration = if (usable.size >= 5) Statistics.mean(usable) else null
        val end = slideSamples.lastOrNull()?.first ?: start.first
        slideSamples.clear()
        return SlideEvent(start.second, acceleration, end - start.first)
    }

    fun reset() {
        history.clear()
        candidateStart = null
        slideStart = null
        slideSamples.clear()
    }

    companion object {
        /**
         * Splits gravity (g, pointing down, device frame, phone lying on the board) and the phone's
         * own acceleration (g, physical direction: Android's linear acceleration) into the board's
         * incline (radians) and the acceleration down the slope (m/s²).
         */
        fun inclineComponents(gravity: Vec3, acceleration: Vec3): Pair<Double, Double> {
            val n = gravity.length
            if (n <= 0) return 0.0 to 0.0
            val angle = acos(minOf(1.0, abs(gravity.z) / n))
            val planarLength = sqrt(gravity.x * gravity.x + gravity.y * gravity.y)
            if (planarLength <= 1e-6) return angle to 0.0
            val dx = gravity.x / planarLength
            val dy = gravity.y / planarLength
            val along = (acceleration.x * dx + acceleration.y * dy) * Mechanics.STANDARD_GRAVITY
            return angle to along
        }
    }
}
