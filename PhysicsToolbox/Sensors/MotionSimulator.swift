import Foundation
import ToolboxKit

/// Generates believable motion data for demo mode, sample by sample at 100 Hz.
struct MotionSimulator {
    private(set) var time: Double = 0
    private var noise = SignalGenerator(waveform: .whiteNoise, amplitude: 1)
    private var previousAttitude = SIMD3<Double>(repeating: 0)
    let dt = 0.01

    private mutating func n(_ scale: Double) -> Double {
        Double(noise.render(count: 1, sampleRate: 100)[0]) * scale
    }

    /// Gravity for a phone lying face up, tilted by roll (about y) and pitch (about x).
    private func gravity(roll: Double, pitch: Double) -> SIMD3<Double> {
        SIMD3(-sin(roll) * cos(pitch), -sin(pitch), -cos(roll) * cos(pitch))
    }

    mutating func next(scenario: MotionScenario) -> MotionSample {
        time += dt
        let t = time
        var roll = 0.0, pitch = 0.0, yaw = 0.2 * t
        var user = SIMD3<Double>(n(0.004), n(0.004), n(0.004))
        var g: SIMD3<Double>

        switch scenario {
        case .handheld:
            roll = 3.0.radians * sin(0.31 * t) + 0.4.radians * sin(2.1 * t)
            pitch = 2.0.radians * sin(0.23 * t + 1)
            g = gravity(roll: roll, pitch: pitch)
            user += SIMD3(0.03 * sin(2 * .pi * 1.3 * t), 0.02 * sin(2 * .pi * 0.9 * t), 0.04 * sin(2 * .pi * 1.7 * t))
        case .pendulum:
            // Phone hanging upright on a 1 m string, swinging in the screen plane.
            let period = Mechanics.pendulumPeriod(length: 1.0, amplitude: 12.0.radians)
            let theta = 12.0.radians * exp(-0.01 * t) * cos(2 * .pi * t / period)
            g = SIMD3(sin(theta), -cos(theta), 0)
            roll = theta
            pitch = .pi / 2
            yaw = 0
        case .spring:
            // Hanging upright, bouncing on a spring with a 0.8 s period.
            g = SIMD3(0, -1, 0)
            pitch = .pi / 2
            yaw = 0
            user.y += 0.3 * exp(-0.03 * t) * sin(2 * .pi * t / 0.8)
        case .freeFall:
            // Lying flat; dropped every 5 s for 0.45 s, then a bump on the cushion.
            g = SIMD3(0, 0, -1)
            let phase = t.truncatingRemainder(dividingBy: 5)
            if phase > 2, phase < 2.45 {
                user = -g + SIMD3(n(0.02), n(0.02), n(0.02))
            } else if phase >= 2.45, phase < 2.52 {
                user = SIMD3(0, 0, -2.5 * sin((phase - 2.45) / 0.07 * .pi))
            }
        case .slide:
            // A board tilted up slowly; the phone slides at 20° every 15 s.
            let phase = t.truncatingRemainder(dividingBy: 15)
            let angle = min(phase / 10, 1) * 20.0.radians
            pitch = angle
            g = gravity(roll: 0, pitch: angle)
            if phase > 10.2, phase < 11 {
                let a = Mechanics.standardGravity * (sin(20.0.radians) - 0.28 * cos(20.0.radians))
                user.y -= a / Mechanics.standardGravity
            } else if phase >= 11, phase < 11.05 {
                user.y += 0.6
            }
        case .spin:
            // Lying flat on a turntable at 33⅓ rpm.
            yaw = 2 * .pi * (100.0 / 3 / 60) * t
            g = SIMD3(0, 0, -1)
        case .vibration:
            g = SIMD3(0, 0, -1)
            user += SIMD3(0.01 * sin(2 * .pi * 24.5 * t), 0.006 * sin(2 * .pi * 12.2 * t), 0.05 * sin(2 * .pi * 24.5 * t + 0.3) + 0.02 * sin(2 * .pi * 49 * t))
        }

        // Unwrapped for the rate; reported in CoreMotion's ±180° range.
        let attitude = SIMD3(roll, pitch, yaw)
        var rate = (attitude - previousAttitude) / dt
        if scenario == .pendulum { rate = SIMD3(0, 0, rate.x) } // swing is about the screen normal
        if time <= dt { rate = .zero }
        previousAttitude = attitude
        rate += SIMD3(n(0.003), n(0.003), n(0.003))

        // Earth's field: 25 µT horizontal toward north, 40 µT down; rotated by yaw.
        let field = SIMD3(25 * cos(yaw), -25 * sin(yaw), -40) + SIMD3(n(0.3), n(0.3), n(0.3))
        var heading = (-yaw).degrees.truncatingRemainder(dividingBy: 360)
        if heading < 0 { heading += 360 }

        return MotionSample(time: t, gravity: g, userAcceleration: user, rotationRate: rate,
                            attitude: SIMD3(Inclinometer.wrap(roll.degrees), Inclinometer.wrap(pitch.degrees), Inclinometer.wrap(yaw.degrees)) * (.pi / 180),
                            magneticField: field, magneticAccuracy: 2, heading: heading)
    }
}
