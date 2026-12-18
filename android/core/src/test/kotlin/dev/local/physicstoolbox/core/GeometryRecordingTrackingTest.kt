package dev.local.physicstoolbox.core

import dev.local.physicstoolbox.core.geometry.MeasureGeometry
import dev.local.physicstoolbox.core.physics.Mechanics
import dev.local.physicstoolbox.core.recording.SampleSeries
import dev.local.physicstoolbox.core.signal.Vec3
import dev.local.physicstoolbox.core.tracking.ColorBlobTracker
import dev.local.physicstoolbox.core.tracking.Kinematics
import dev.local.physicstoolbox.core.tracking.PixelOrder
import dev.local.physicstoolbox.core.tracking.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class GeometryTest {
    private fun v(x: Double, y: Double, z: Double) = Vec3(x, y, z)

    @Test fun lengthsAreaAngle() {
        val square = listOf(v(0.0, 0.0, 0.0), v(1.0, 0.0, 0.0), v(1.0, 0.0, 1.0), v(0.0, 0.0, 1.0))
        assertEquals(1.0, MeasureGeometry.polygonArea(square), 1e-9)
        assertEquals(4.0, MeasureGeometry.perimeter(square), 1e-9)
        val path = listOf(v(0.0, 0.0, 0.0), v(3.0, 0.0, 0.0), v(3.0, 4.0, 0.0))
        assertEquals(listOf(3.0, 4.0), MeasureGeometry.segmentLengths(path))
        assertEquals(PI / 2, MeasureGeometry.angle(v(3.0, 0.0, 0.0), v(0.0, 0.0, 0.0), v(3.0, 4.0, 0.0)), 1e-9)
        val triangle = listOf(v(0.0, 0.0, 0.0), v(2.0, 0.0, 0.0), v(0.0, 1.2, 1.6))
        assertEquals(2.0, MeasureGeometry.polygonArea(triangle), 1e-9)
    }

    @Test fun heightFromAimingRay() {
        val camera = v(0.0, 1.5, 2.0)
        val target = v(0.0, 1.8, 0.0)
        val up = v(0.0, 1.0, 0.0)
        val top = expectNotNull(MeasureGeometry.closestPointOnLine(Vec3.ZERO, up, camera, target - camera))
        assertEquals(1.8, top.y, 1e-9)
        val off = expectNotNull(MeasureGeometry.closestPointOnLine(Vec3.ZERO, up, camera, v(0.05, 1.8, 0.0) - camera))
        assertEquals(1.8, off.y, 0.01)
    }
}

class RecordingTest {
    @Test fun csvRoundTrip() {
        val series = SampleSeries(listOf("x (g)", "y (g)", "label, with comma"))
        series.append(0.0, doubleArrayOf(0.1, -0.25, 3.0))
        series.append(0.01, doubleArrayOf(1e-7, 12345.678, -0.5))
        val csv = series.csv()
        assertTrue(csv, csv.startsWith("time (s),x (g),y (g),\"label, with comma\"\n0,0.1,-0.25,3\n"))
        assertEquals(series, SampleSeries.parse(csv))
    }

    @Test fun badRowIsReported() {
        try {
            SampleSeries.parse("time (s),a\n0,1\n0.1,oops\n")
            fail("expected a parse error")
        } catch (e: SampleSeries.ParseException) {
            assertEquals(3, e.line)
        }
    }
}

class TrackingTest {
    /** Draws a red disc on a grey background into an RGBA frame. */
    private fun frame(width: Int, height: Int, cx: Double, cy: Double, radius: Double): ByteArray {
        val pixels = ByteArray(width * height * 4)
        for (y in 0 until height) for (x in 0 until width) {
            val p = (y * width + x) * 4
            val dx = x + 0.5 - cx
            val dy = y + 0.5 - cy
            val inside = dx * dx + dy * dy <= radius * radius
            pixels[p] = (if (inside) 220 else 128).toByte()
            pixels[p + 1] = (if (inside) 30 else 128).toByte()
            pixels[p + 2] = (if (inside) 40 else 128).toByte()
            pixels[p + 3] = 255.toByte()
        }
        return pixels
    }

    /** A 240 fps clip of a ball in free fall, 4 mm per pixel: the parabola fit must recover g within 3 %. */
    @Test fun freeFallClipGivesG() {
        val width = 120
        val height = 400
        val fps = 240.0
        val scale = 0.004
        val g = Mechanics.STANDARD_GRAVITY
        val tracker = ColorBlobTracker(Triple(220, 30, 40), 60.0, 30)
        val points = mutableListOf<TrackPoint>()
        for (i in 0 until 120) {
            val t = i / fps
            val fallen = 0.5 * g * t * t
            val pixels = frame(width, height, 60.3, 20.0 + fallen / scale, 7.0)
            val blob = tracker.locate(pixels, width, height, width * 4, PixelOrder.RGBA) ?: error("lost the ball in frame $i")
            val (mx, my) = Kinematics.metres(blob.x, blob.y, 0.0, height.toDouble(), scale)
            points += TrackPoint(t, mx, my)
        }
        val fit = expectNotNull(Kinematics.fitConstantAcceleration(points))
        assertTrue("a = ${fit.ay}", abs(-fit.ay - g) / g < 0.03)
        assertTrue(abs(fit.ax) < 0.3)
        assertTrue(fit.r2y > 0.999)
        val v = Kinematics.velocities(points)
        assertEquals(-g * 0.25, v[60].vy, 0.15)
    }

    @Test fun scaleFromKnownLength() {
        assertEquals(0.002, expectNotNull(Kinematics.metresPerPixel(10.0, 10.0, 310.0, 410.0, 1.0)), 1e-12)
    }
}
