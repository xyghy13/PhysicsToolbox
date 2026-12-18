package dev.local.physicstoolbox.core.tracking

import dev.local.physicstoolbox.core.signal.Statistics
import kotlin.math.sqrt

enum class PixelOrder { BGRA, RGBA }

data class BlobObservation(
    /** Centroid in pixels, origin top-left, y down. */
    val x: Double,
    val y: Double,
    val pixelCount: Int,
)

/**
 * Finds a coloured object in a frame: the centroid of pixels close to a target colour.
 * Used by video motion tracking on downscaled frames.
 */
class ColorBlobTracker(
    var target: Triple<Int, Int, Int>,
    /** Maximum Euclidean RGB distance (0...441) for a pixel to match. */
    var tolerance: Double = 70.0,
    /** When set, only pixels within this radius of the last position are searched. */
    var searchRadius: Int? = null,
    /** Fewest matching pixels for a detection. */
    var minimumPixels: Int = 4,
) {
    var lastPosition: Pair<Double, Double>? = null
        private set

    fun reset() {
        lastPosition = null
    }

    fun locate(pixels: ByteArray, width: Int, height: Int, bytesPerRow: Int, order: PixelOrder): BlobObservation? {
        var x0 = 0
        var x1 = width
        var y0 = 0
        var y1 = height
        val radius = searchRadius
        val last = lastPosition
        if (radius != null && last != null) {
            x0 = maxOf(0, last.first.toInt() - radius)
            x1 = minOf(width, last.first.toInt() + radius + 1)
            y0 = maxOf(0, last.second.toInt() - radius)
            y1 = minOf(height, last.second.toInt() + radius + 1)
        }
        scan(pixels, x0, x1, y0, y1, bytesPerRow, order)?.let {
            lastPosition = it.x to it.y
            return it
        }
        // Lost it inside the window: search the whole frame once.
        if (x0 != 0 || y0 != 0 || x1 != width || y1 != height) {
            scan(pixels, 0, width, 0, height, bytesPerRow, order)?.let {
                lastPosition = it.x to it.y
                return it
            }
        }
        return null
    }

    private fun scan(p: ByteArray, x0: Int, x1: Int, y0: Int, y1: Int, bytesPerRow: Int, order: PixelOrder): BlobObservation? {
        val limit = (tolerance * tolerance).toInt()
        val (tr, tg, tb) = target
        val ri = if (order == PixelOrder.BGRA) 2 else 0
        val bi = if (order == PixelOrder.BGRA) 0 else 2
        var sumX = 0L
        var sumY = 0L
        var count = 0
        for (y in y0 until y1) {
            val row = y * bytesPerRow
            for (x in x0 until x1) {
                val i = row + x * 4
                val dr = (p[i + ri].toInt() and 0xFF) - tr
                val dg = (p[i + 1].toInt() and 0xFF) - tg
                val db = (p[i + bi].toInt() and 0xFF) - tb
                if (dr * dr + dg * dg + db * db <= limit) {
                    sumX += x
                    sumY += y
                    count++
                }
            }
        }
        if (count < minimumPixels) return null
        // +0.5: centroid of pixel centres.
        return BlobObservation(sumX.toDouble() / count + 0.5, sumY.toDouble() / count + 0.5, count)
    }
}

data class TrackPoint(
    val time: Double,
    /** Metres, x to the right, y up. */
    val x: Double,
    val y: Double,
)

data class Velocity(val time: Double, val vx: Double, val vy: Double)

object Kinematics {
    /** Converts a pixel position (y down) to metres (y up) relative to an origin pixel. */
    fun metres(pixelX: Double, pixelY: Double, originX: Double, originY: Double, metresPerPixel: Double): Pair<Double, Double> =
        (pixelX - originX) * metresPerPixel to (originY - pixelY) * metresPerPixel

    /** Scale from two pixel positions a known distance apart. */
    fun metresPerPixel(ax: Double, ay: Double, bx: Double, by: Double, length: Double): Double? {
        val d = sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
        return if (d > 0) length / d else null
    }

    /** Velocities by central differences (one-sided at the ends). */
    fun velocities(points: List<TrackPoint>): List<Velocity> {
        if (points.size < 2) return emptyList()
        return points.indices.map { i ->
            val a = points[maxOf(0, i - 1)]
            val b = points[minOf(points.size - 1, i + 1)]
            val dt = b.time - a.time
            if (dt > 0) Velocity(points[i].time, (b.x - a.x) / dt, (b.y - a.y) / dt) else Velocity(points[i].time, 0.0, 0.0)
        }
    }

    data class AccelerationFit(
        /** Fitted acceleration, m/s², per axis. */
        val ax: Double,
        val ay: Double,
        /** Velocity at t = 0 of the fit window. */
        val vx0: Double,
        val vy0: Double,
        val r2y: Double,
    )

    /** Fits x(t) and y(t) with parabolas: constant acceleration (projectile, free fall, incline). */
    fun fitConstantAcceleration(points: List<TrackPoint>): AccelerationFit? {
        if (points.size < 5) return null
        val t0 = points[0].time
        val t = DoubleArray(points.size) { points[it].time - t0 }
        val fx = Statistics.quadraticFit(t, DoubleArray(points.size) { points[it].x }) ?: return null
        val fy = Statistics.quadraticFit(t, DoubleArray(points.size) { points[it].y }) ?: return null
        return AccelerationFit(2 * fx.c2, 2 * fy.c2, fx.c1, fy.c1, fy.r2)
    }
}
