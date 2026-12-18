import Foundation

/// One-pole low-pass filter (exponential smoothing).
public struct LowPassFilter: Sendable {
    public var alpha: Double
    public private(set) var value: Double?

    /// - Parameters:
    ///   - timeConstant: seconds; larger is smoother.
    ///   - sampleInterval: seconds between samples.
    public init(timeConstant: Double, sampleInterval: Double) {
        alpha = timeConstant > 0 ? 1 - exp(-sampleInterval / timeConstant) : 1
    }

    @discardableResult
    public mutating func callAsFunction(_ x: Double) -> Double {
        let next = value.map { $0 + alpha * (x - $0) } ?? x
        value = next
        return next
    }

    public mutating func reset() { value = nil }
}

/// Low-pass for 3-axis vectors.
public struct VectorLowPassFilter: Sendable {
    public var alpha: Double
    public private(set) var value: SIMD3<Double>?

    public init(timeConstant: Double, sampleInterval: Double) {
        alpha = timeConstant > 0 ? 1 - exp(-sampleInterval / timeConstant) : 1
    }

    @discardableResult
    public mutating func callAsFunction(_ x: SIMD3<Double>) -> SIMD3<Double> {
        let next = value.map { $0 + alpha * (x - $0) } ?? x
        value = next
        return next
    }

    public mutating func reset() { value = nil }
}

/// Smooths an angle in degrees, handling the wrap at 360°.
public struct AngleLowPassFilter: Sendable {
    private var x = LowPassFilter(timeConstant: 0, sampleInterval: 1)
    private var y = LowPassFilter(timeConstant: 0, sampleInterval: 1)

    public init(timeConstant: Double, sampleInterval: Double) {
        x = LowPassFilter(timeConstant: timeConstant, sampleInterval: sampleInterval)
        y = LowPassFilter(timeConstant: timeConstant, sampleInterval: sampleInterval)
    }

    public mutating func callAsFunction(_ degrees: Double) -> Double {
        let r = degrees * .pi / 180
        let sx = x(cos(r)), sy = y(sin(r))
        var d = atan2(sy, sx) * 180 / .pi
        if d < 0 { d += 360 }
        return d
    }
}
