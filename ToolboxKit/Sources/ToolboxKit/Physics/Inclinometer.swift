import Foundation

/// Tilt angles from the gravity vector, in the device frame used by Core Motion
/// (x to the right, y to the top of the screen, z out of the screen; a phone lying
/// face up reads gravity ≈ (0, 0, -1) g).
public enum Inclinometer {
    public static let degreesPerRadian = 180 / Double.pi

    /// Whether the phone is lying closer to flat than to standing on an edge.
    public static func isFlat(gravity g: SIMD3<Double>) -> Bool {
        let n = length(g)
        return n > 0 && abs(g.z) / n > 0.7
    }

    /// Tilt of a phone lying roughly flat, in degrees: `x` is positive when the right edge is
    /// raised, `y` when the top edge is raised. A perfectly level phone reads (0, 0).
    public static func flatTilt(gravity g: SIMD3<Double>) -> (x: Double, y: Double) {
        let down = g.z <= 0 ? -g.z : g.z // works face up or face down
        return (atan2(-g.x, down) * degreesPerRadian, atan2(-g.y, down) * degreesPerRadian)
    }

    /// Angle between the screen and the horizontal plane, degrees (0 = flat).
    public static func inclination(gravity g: SIMD3<Double>) -> Double {
        let n = length(g)
        guard n > 0 else { return 0 }
        return acos(min(1, abs(g.z) / n)) * degreesPerRadian
    }

    /// Rotation of the phone in the screen plane, degrees, 0 when standing upright in portrait,
    /// increasing clockwise (as seen from the front), range -180...180.
    public static func screenRotation(gravity g: SIMD3<Double>) -> Double {
        atan2(g.x, -g.y) * degreesPerRadian
    }

    /// For a phone standing on any edge: how far that edge is from level, degrees.
    /// Positive means clockwise. Snaps to the nearest edge (0°, 90°, 180°, 270°).
    public static func edgeTilt(gravity g: SIMD3<Double>) -> Double {
        let rotation = screenRotation(gravity: g)
        return rotation - (rotation / 90).rounded() * 90
    }

    /// Angle in degrees between two vectors.
    public static func angle(between a: SIMD3<Double>, and b: SIMD3<Double>) -> Double {
        let na = length(a), nb = length(b)
        guard na > 0, nb > 0 else { return 0 }
        let c = max(-1, min(1, (a.x * b.x + a.y * b.y + a.z * b.z) / (na * nb)))
        return acos(c) * degreesPerRadian
    }

    /// Wraps an angle in degrees into -180...180.
    public static func wrap(_ degrees: Double) -> Double {
        var d = degrees.truncatingRemainder(dividingBy: 360)
        if d > 180 { d -= 360 }
        if d < -180 { d += 360 }
        return d
    }

    static func length(_ v: SIMD3<Double>) -> Double {
        (v.x * v.x + v.y * v.y + v.z * v.z).squareRoot()
    }
}
