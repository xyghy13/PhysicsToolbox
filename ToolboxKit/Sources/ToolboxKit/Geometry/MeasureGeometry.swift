import simd

/// Geometry for the AR ruler: points are world positions in metres.
public enum MeasureGeometry {
    public static func segmentLengths(_ points: [SIMD3<Float>]) -> [Float] {
        guard points.count >= 2 else { return [] }
        return zip(points, points.dropFirst()).map { simd_distance($0, $1) }
    }

    public static func pathLength(_ points: [SIMD3<Float>]) -> Float {
        segmentLengths(points).reduce(0, +)
    }

    /// Perimeter of the closed polygon.
    public static func perimeter(_ points: [SIMD3<Float>]) -> Float {
        guard points.count >= 3, let first = points.first, let last = points.last else { return pathLength(points) }
        return pathLength(points) + simd_distance(last, first)
    }

    /// Area of a planar polygon in 3D (Newell's method). Points in order around the edge.
    public static func polygonArea(_ points: [SIMD3<Float>]) -> Float {
        guard points.count >= 3 else { return 0 }
        var normal = SIMD3<Float>(repeating: 0)
        for i in 0..<points.count {
            let a = points[i], b = points[(i + 1) % points.count]
            normal += simd_cross(a, b)
        }
        return simd_length(normal) / 2
    }

    /// Angle (radians) at `vertex` between the rays to `a` and `b`.
    public static func angle(at vertex: SIMD3<Float>, _ a: SIMD3<Float>, _ b: SIMD3<Float>) -> Float {
        let u = a - vertex, v = b - vertex
        let lu = simd_length(u), lv = simd_length(v)
        guard lu > 0, lv > 0 else { return 0 }
        return acos(max(-1, min(1, simd_dot(u, v) / (lu * lv))))
    }

    /// The point on the line `lineOrigin + s·lineDirection` closest to the ray
    /// `rayOrigin + t·rayDirection` (t ≥ 0). Used for height: the line is the vertical through a
    /// point on the floor, the ray is the camera's aim. Nil when they are parallel.
    public static func closestPointOnLine(lineOrigin p: SIMD3<Float>, lineDirection u: SIMD3<Float>,
                                          rayOrigin q: SIMD3<Float>, rayDirection v: SIMD3<Float>) -> SIMD3<Float>? {
        let u = simd_normalize(u), v = simd_normalize(v)
        let w = p - q
        let b = simd_dot(u, v)
        let d = simd_dot(u, w), e = simd_dot(v, w)
        let denominator = 1 - b * b
        guard denominator > 1e-6 else { return nil }
        let t = (e - b * d) / denominator
        // If the closest approach is behind the camera, use the ray's origin instead.
        let s = t < 0 ? -d : (b * e - d) / denominator
        return p + s * u
    }
}
