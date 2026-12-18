package dev.local.physicstoolbox.core.geometry

import dev.local.physicstoolbox.core.signal.Vec3
import kotlin.math.acos

/** Geometry for the AR ruler: points are world positions in metres. */
object MeasureGeometry {
    fun segmentLengths(points: List<Vec3>): List<Double> =
        if (points.size < 2) emptyList() else points.zipWithNext { a, b -> a.distance(b) }

    fun pathLength(points: List<Vec3>): Double = segmentLengths(points).sum()

    /** Perimeter of the closed polygon. */
    fun perimeter(points: List<Vec3>): Double =
        if (points.size < 3) pathLength(points) else pathLength(points) + points.last().distance(points.first())

    /** Area of a planar polygon in 3D (Newell's method). Points in order around the edge. */
    fun polygonArea(points: List<Vec3>): Double {
        if (points.size < 3) return 0.0
        var normal = Vec3.ZERO
        for (i in points.indices) normal += points[i] cross points[(i + 1) % points.size]
        return normal.length / 2
    }

    /** Angle (radians) at [vertex] between the rays to [a] and [b]. */
    fun angle(vertex: Vec3, a: Vec3, b: Vec3): Double {
        val u = a - vertex
        val v = b - vertex
        val lu = u.length
        val lv = v.length
        if (lu <= 0 || lv <= 0) return 0.0
        return acos(((u dot v) / (lu * lv)).coerceIn(-1.0, 1.0))
    }

    /**
     * The point on the line `lineOrigin + s·lineDirection` closest to the ray `rayOrigin + t·rayDirection`
     * (t ≥ 0). Used for height: the line is the vertical through a point on the floor, the ray is the
     * camera's aim. Null when they are parallel.
     */
    fun closestPointOnLine(lineOrigin: Vec3, lineDirection: Vec3, rayOrigin: Vec3, rayDirection: Vec3): Vec3? {
        val u = lineDirection.normalized()
        val v = rayDirection.normalized()
        val w = lineOrigin - rayOrigin
        val b = u dot v
        val d = u dot w
        val e = v dot w
        val denominator = 1 - b * b
        if (denominator <= 1e-6) return null
        val t = (e - b * d) / denominator
        // If the closest approach is behind the camera, use the ray's origin instead.
        val s = if (t < 0) -d else (b * e - d) / denominator
        return lineOrigin + u * s
    }
}
