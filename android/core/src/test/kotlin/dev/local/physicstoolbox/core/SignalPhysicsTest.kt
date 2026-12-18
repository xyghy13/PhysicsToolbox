package dev.local.physicstoolbox.core

import dev.local.physicstoolbox.core.dsp.SignalGenerator
import dev.local.physicstoolbox.core.dsp.Waveform
import dev.local.physicstoolbox.core.physics.Barometric
import dev.local.physicstoolbox.core.physics.FreeFallDetector
import dev.local.physicstoolbox.core.physics.FreeFallEvent
import dev.local.physicstoolbox.core.physics.Inclinometer
import dev.local.physicstoolbox.core.physics.Mechanics
import dev.local.physicstoolbox.core.physics.Photometry
import dev.local.physicstoolbox.core.physics.Rangefinder
import dev.local.physicstoolbox.core.physics.RGBColor
import dev.local.physicstoolbox.core.physics.SlideDetector
import dev.local.physicstoolbox.core.physics.SlideEvent
import dev.local.physicstoolbox.core.signal.AngleLowPassFilter
import dev.local.physicstoolbox.core.signal.DoubleRing
import dev.local.physicstoolbox.core.signal.LowPassFilter
import dev.local.physicstoolbox.core.signal.PeriodEstimator
import dev.local.physicstoolbox.core.signal.RingBuffer
import dev.local.physicstoolbox.core.signal.Statistics
import dev.local.physicstoolbox.core.signal.UniformResampler
import dev.local.physicstoolbox.core.signal.Vec3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tan

class SignalTest {
    @Test fun ringBufferKeepsNewest() {
        val buffer = RingBuffer<Int>(3)
        buffer.appendAll(listOf(1, 2, 3, 4, 5))
        assertEquals(listOf(3, 4, 5), buffer.elements)
        assertEquals(3, buffer.first)
        assertEquals(5, buffer.last)
        assertEquals(listOf(4, 5), buffer.suffix(2))
        buffer.clear()
        assertTrue(buffer.isEmpty)
        val ring = DoubleRing(3)
        listOf(1.0, 2.0, 3.0, 4.0).forEach(ring::append)
        assertArrayEquals(doubleArrayOf(2.0, 3.0, 4.0), ring.toArray(), 0.0)
        assertArrayEquals(doubleArrayOf(3.0, 4.0), ring.suffix(2), 0.0)
        assertEquals(4.0, ring.last!!, 0.0)
    }

    @Test fun linearAndQuadraticFits() {
        val x = DoubleArray(50) { it * 0.1 }
        val line = expectNotNull(Statistics.linearFit(x, DoubleArray(50) { 3 - 2 * x[it] }))
        assertEquals(-2.0, line.slope, 1e-9)
        assertEquals(3.0, line.intercept, 1e-9)
        val q = expectNotNull(Statistics.quadraticFit(x, DoubleArray(50) { 1 + 0.5 * x[it] - 4.9 * x[it] * x[it] }))
        assertEquals(1.0, q.c0, 1e-6)
        assertEquals(0.5, q.c1, 1e-6)
        assertEquals(-4.9, q.c2, 1e-6)
        assertTrue(q.r2 > 0.999999)
    }

    /** A pendulum sampled at 100 Hz for 30 s, slightly damped and noisy. */
    private fun pendulumSignal(period: Double, noise: Double = 0.02): DoubleArray {
        val n = SignalGenerator(Waveform.WHITE_NOISE, amplitude = noise).render(3000, 100.0)
        return DoubleArray(3000) { i ->
            val t = i * 0.01
            exp(-0.02 * t) * cos(2 * PI * t / period + 0.3) + n[i]
        }
    }

    @Test fun zeroCrossingPeriodGivesG() {
        val period = Mechanics.pendulumPeriod(1.0)
        val estimate = expectNotNull(PeriodEstimator.zeroCrossings(pendulumSignal(period), 0.01))
        assertTrue("T = ${estimate.period}", abs(estimate.period - period) / period < 0.001)
        val g = Mechanics.pendulumGravity(1.0, estimate.period)
        assertTrue("g = $g", abs(g - Mechanics.STANDARD_GRAVITY) / Mechanics.STANDARD_GRAVITY < 0.005)
        assertTrue(estimate.cycles >= 13)
    }

    @Test fun autocorrelationPeriod() {
        val period = 2.006
        val estimate = expectNotNull(PeriodEstimator.autocorrelation(pendulumSignal(period, 0.1), 0.01, 0.3, 5.0))
        assertTrue("T = ${estimate.period}", abs(estimate.period - period) / period < 0.003)
    }

    @Test fun dominantFrequencyOfVibration() {
        val x = DoubleArray(1024) { 0.05 * sin(2 * PI * 12.5 * it / 100) + 1 } // 12.5 Hz, 1 g offset
        val peak = expectNotNull(PeriodEstimator.dominantFrequency(x, 100.0))
        assertEquals(12.5, peak.frequency, 0.1)
        assertEquals(0.05, peak.amplitude, 0.005)
    }

    @Test fun lowPassConverges() {
        val filter = LowPassFilter(0.1, 0.01)
        var y = 0.0
        filter(0.0)
        repeat(100) { y = filter(1.0) }
        assertEquals(1.0, y, 1e-3)
        val angle = AngleLowPassFilter(0.05, 0.01)
        angle(359.0)
        val mid = angle(1.0)
        assertTrue("wraps through 0, got $mid", mid > 355 || mid < 5)
    }

    /** Jittery ~97 Hz timestamps become an exact 100 Hz grid, so periods come out right. */
    @Test fun resamplerGivesExactGrid() {
        val resampler = UniformResampler(100.0)
        val out = mutableListOf<Double>()
        var t = 0.0
        var k = 0
        val period = 1.7
        while (t < 20) {
            out += resampler.add(t, sin(2 * PI * t / period)).toList()
            t += 1 / 97.0 + (if (k++ % 3 == 0) 0.002 else -0.001)
        }
        val estimate = expectNotNull(PeriodEstimator.zeroCrossings(out.toDoubleArray(), 0.01))
        assertEquals(period, estimate.period, 0.002)
        // Values sit on the grid: sample k is sin(2π·k·0.01/T).
        assertEquals(sin(2 * PI * 0.5 / period), out[50], 0.01)
    }
}

class PhysicsTest {
    @Test fun standardAtmosphere() {
        assertEquals(1013.25, Barometric.pressure(0.0), 1e-9)
        assertEquals(898.76, Barometric.pressure(1000.0), 0.1)
        assertEquals(701.12, Barometric.pressure(3000.0), 0.2)
        assertEquals(1000.0, Barometric.altitude(898.76), 1.0)
        val slp = Barometric.seaLevelPressure(Barometric.pressure(250.0, 1020.0), 250.0)
        assertEquals(1020.0, slp, 1e-6)
        assertEquals(3, Barometric.floors(8.7))
        assertEquals(100.0, Barometric.boilingPoint(1013.25), 0.1)
    }

    @Test fun pressureTendency() {
        val times = DoubleArray(60) { it * 60.0 }
        val pressures = DoubleArray(60) { 1012 - 0.5 * times[it] / 3600 }
        assertEquals(-1.5, expectNotNull(Barometric.tendency(times, pressures)), 1e-6)
    }

    @Test fun mechanics() {
        val t = Mechanics.pendulumPeriod(0.5, amplitude = 0.5)
        assertEquals(Mechanics.STANDARD_GRAVITY, Mechanics.pendulumGravity(0.5, t, 0.5), 1e-9)
        assertEquals(27.0, Mechanics.springConstant(0.171, 0.5), 0.01)
        assertEquals(1.0, Mechanics.staticFriction(PI / 4), 1e-12)
        val angle = 20 * PI / 180
        val a = Mechanics.STANDARD_GRAVITY * (sin(angle) - 0.3 * cos(angle))
        assertEquals(0.3, Mechanics.kineticFriction(angle, a), 1e-12)
        assertEquals(0.99291, Mechanics.fallHeight(0.45), 1e-4)
        assertEquals(60.0, Mechanics.rpm(2 * PI), 1e-12)
    }

    @Test fun inclinometer() {
        val flat = Vec3(0.0, 0.0, -1.0)
        assertTrue(Inclinometer.isFlat(flat))
        assertEquals(0.0, Inclinometer.flatTilt(flat).first, 0.0)
        val r = 10 * PI / 180
        // Right edge raised by 10°: gravity tips toward -x.
        val tilted = Vec3(-sin(r), 0.0, -cos(r))
        assertEquals(10.0, Inclinometer.flatTilt(tilted).first, 1e-9)
        assertEquals(10.0, Inclinometer.inclination(tilted), 1e-9)
        // Upright portrait, rotated 3° clockwise.
        val r3 = 3 * PI / 180
        val upright = Vec3(sin(r3), -cos(r3), 0.0)
        assertFalse(Inclinometer.isFlat(upright))
        assertEquals(3.0, Inclinometer.edgeTilt(upright), 1e-9)
        val r88 = 88 * PI / 180
        assertEquals(-2.0, Inclinometer.edgeTilt(Vec3(sin(r88), -cos(r88), 0.0)), 1e-9)
        assertEquals(90.0, Inclinometer.angle(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)), 1e-9)
        assertEquals(-170.0, Inclinometer.wrap(190.0), 0.0)
    }

    @Test fun rangefinder() {
        // Upright portrait: the back camera looks at the horizon.
        assertEquals(0.0, Inclinometer.cameraDepression(Vec3(0.0, -1.0, 0.0)), 1e-9)
        // Top edge tipped 30° toward the user: the camera looks 30° down.
        val r = 30 * PI / 180
        assertEquals(30.0, Inclinometer.cameraDepression(Vec3(0.0, -cos(r), -sin(r))), 1e-9)
        // Phone at 1.5 m aiming 30° down sees the floor 2.598 m away.
        val d = expectNotNull(Rangefinder.distance(1.5, 30.0))
        assertEquals(2.598, d, 0.001)
        // A 2 m door top at that distance is 10.9° above the horizon.
        val up = Math.toDegrees(kotlin.math.atan((2.0 - 1.5) / d))
        assertEquals(2.0, Rangefinder.height(1.5, d, -up), 1e-9)
        assertEquals(null, Rangefinder.distance(1.5, 0.1))
    }

    @Test fun photometry() {
        val ev = Photometry.ev100(1.6, 1.0 / 50, 100.0)
        assertEquals(7.0, ev, 1e-9)
        assertEquals(320.0, Photometry.illuminance(ev), 1e-9)
        assertEquals(7.0, Photometry.ev100(320.0), 1e-9)
        assertEquals(8.0, Photometry.sceneEV100(7.0, 0.36), 1e-9)
        assertEquals(5.0, Photometry.ev100(1.6, 1.0 / 50, 400.0), 1e-9)
    }

    @Test fun colour() {
        val white = RGBColor(1.0, 1.0, 1.0)
        val cct = expectNotNull(white.correlatedColorTemperature)
        assertEquals(6504.0, cct, 5.0)
        assertEquals("#FF8000", RGBColor(1.0, 0.5, 0.0).hex)
        val hsv = RGBColor(0.0, 0.0, 1.0).hsv
        assertEquals(240.0, hsv.first, 0.0)
        assertEquals(1.0, hsv.second, 0.0)
        assertEquals(1.0, hsv.third, 0.0)
        assertEquals(1.0, white.luminance, 1e-3)
        assertEquals("#FF0000", RGBColor.fromHsv(0.0, 1.0, 1.0).hex)
    }

    @Test fun freeFallFromSyntheticDrop() {
        val detector = FreeFallDetector()
        var event: FreeFallEvent? = null
        for (i in 0 until 300) {
            val t = i * 0.01
            val a = when {
                t < 1.0 -> 1.0
                t < 1.45 -> 0.04
                t < 1.5 -> 4.0
                else -> 1.0
            }
            detector.process(t, a)?.let { event = it }
        }
        val e = expectNotNull(event)
        assertEquals(0.45, e.duration, 0.012)
        assertEquals(0.993, e.height, 0.06)
    }

    @Test fun slideOnAnIncline() {
        val detector = SlideDetector()
        var event: SlideEvent? = null
        val slideAngle = 20 * PI / 180
        val a = Mechanics.STANDARD_GRAVITY * (sin(slideAngle) - 0.3 * cos(slideAngle))
        val n = SignalGenerator(Waveform.WHITE_NOISE, amplitude = 0.05).render(1500, 100.0)
        for (i in 0 until 1500) {
            val t = i * 0.01
            var angle = minOf(t / 10, 1.0) * slideAngle
            var acceleration = n[i].toDouble()
            if (t >= 10.2 && t < 11.0) acceleration += a
            if (t >= 11.0 && t < 11.05) acceleration = -6.0 // hits the stop
            if (t >= 10) angle = slideAngle
            detector.process(t, angle, acceleration)?.let { event = it }
        }
        val e = expectNotNull(event)
        assertEquals(tan(slideAngle), e.staticFriction, 0.01)
        assertEquals(0.3, expectNotNull(e.kineticFriction), 0.02)
    }

    @Test fun inclineComponents() {
        val angle = 30 * PI / 180
        // Top edge raised: gravity tips toward -y; the phone accelerates toward the bottom edge (-y).
        val g = Vec3(0.0, -sin(angle), -cos(angle))
        val (incline, downSlope) = SlideDetector.inclineComponents(g, Vec3(0.0, -0.1, 0.0))
        assertEquals(angle, incline, 1e-9)
        assertEquals(0.980665, downSlope, 1e-6)
    }
}
