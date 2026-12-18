import Foundation

public enum Mechanics {
    /// Standard gravity, m/s².
    public static let standardGravity = 9.80665

    /// g from a simple pendulum's length (m) and period (s). `amplitude` (radians, from the
    /// vertical) applies the finite-amplitude correction T = T₀(1 + θ²/16 + 11θ⁴/3072).
    public static func pendulumGravity(length: Double, period: Double, amplitude: Double = 0) -> Double {
        let t0 = period / pendulumAmplitudeFactor(amplitude)
        return 4 * .pi * .pi * length / (t0 * t0)
    }

    /// Period of a simple pendulum.
    public static func pendulumPeriod(length: Double, gravity: Double = standardGravity, amplitude: Double = 0) -> Double {
        2 * .pi * (length / gravity).squareRoot() * pendulumAmplitudeFactor(amplitude)
    }

    static func pendulumAmplitudeFactor(_ theta: Double) -> Double {
        let t2 = theta * theta
        return 1 + t2 / 16 + 11 * t2 * t2 / 3072
    }

    /// Spring constant (N/m) from the oscillating mass (kg) and period (s): k = 4π²m/T².
    public static func springConstant(mass: Double, period: Double) -> Double {
        4 * .pi * .pi * mass / (period * period)
    }

    /// Coefficient of static friction from the angle (radians) at which sliding starts.
    public static func staticFriction(angle: Double) -> Double { tan(angle) }

    /// Coefficient of kinetic friction from the incline angle (radians) and the measured
    /// acceleration down the slope (m/s²): a = g(sin θ − μ cos θ).
    public static func kineticFriction(angle: Double, acceleration: Double, gravity: Double = standardGravity) -> Double {
        tan(angle) - acceleration / (gravity * cos(angle))
    }

    /// Drop height (m) for a free-fall time (s).
    public static func fallHeight(duration: Double, gravity: Double = standardGravity) -> Double {
        0.5 * gravity * duration * duration
    }

    /// Speed (m/s) after falling for `duration` seconds.
    public static func impactSpeed(duration: Double, gravity: Double = standardGravity) -> Double {
        gravity * duration
    }

    /// Revolutions per minute from an angular velocity in rad/s.
    public static func rpm(angularVelocity: Double) -> Double {
        abs(angularVelocity) * 60 / (2 * .pi)
    }

    /// Centripetal acceleration (m/s²) at radius r for angular velocity ω.
    public static func centripetalAcceleration(angularVelocity: Double, radius: Double) -> Double {
        angularVelocity * angularVelocity * radius
    }
}
