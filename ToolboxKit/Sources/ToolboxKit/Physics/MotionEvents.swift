import Foundation

public struct FreeFallEvent: Sendable, Equatable {
    public var start: Double
    public var end: Double
    public var duration: Double { end - start }
    public var height: Double { Mechanics.fallHeight(duration: duration) }
    public var impactSpeed: Double { Mechanics.impactSpeed(duration: duration) }
}

/// Detects a drop: the accelerometer reads close to 0 g while the phone is falling freely.
public struct FreeFallDetector: Sendable {
    /// Total acceleration (g) below which the phone counts as falling.
    public var threshold: Double
    /// Shortest fall reported, seconds (ignores brief dips while handling the phone).
    public var minimumDuration: Double
    private var previous: (time: Double, value: Double)?
    private var fallStart: Double?

    public init(threshold: Double = 0.3, minimumDuration: Double = 0.08) {
        self.threshold = threshold
        self.minimumDuration = minimumDuration
    }

    public var isFalling: Bool { fallStart != nil }

    /// Feed total acceleration magnitude in g; returns an event when a fall ends.
    public mutating func process(time: Double, acceleration: Double) -> FreeFallEvent? {
        defer { previous = (time, acceleration) }
        guard let prev = previous else {
            if acceleration < threshold { fallStart = time }
            return nil
        }
        // Linear interpolation of when the threshold was crossed between the two samples.
        func crossing() -> Double {
            let span = acceleration - prev.value
            guard span != 0 else { return time }
            return prev.time + (threshold - prev.value) / span * (time - prev.time)
        }
        if fallStart == nil, prev.value >= threshold, acceleration < threshold {
            fallStart = crossing()
        } else if let start = fallStart, acceleration >= threshold {
            fallStart = nil
            let end = crossing()
            if end - start >= minimumDuration {
                return FreeFallEvent(start: start, end: end)
            }
        }
        return nil
    }

    public mutating func reset() {
        previous = nil
        fallStart = nil
    }
}

public struct SlideEvent: Sendable, Equatable {
    /// Incline angle (radians) just before sliding started.
    public var angle: Double
    /// Mean acceleration down the slope while sliding (m/s²), if the slide lasted long enough.
    public var acceleration: Double?
    public var duration: Double

    public var staticFriction: Double { Mechanics.staticFriction(angle: angle) }
    public var kineticFriction: Double? {
        acceleration.map { Mechanics.kineticFriction(angle: angle, acceleration: $0) }
    }
}

/// Friction lab: the phone lies on a board that is tilted slowly until the phone slides.
/// Detects the start of the slide from the acceleration down the slope, reports the angle just
/// before it (static friction) and the mean acceleration during it (kinetic friction).
public struct SlideDetector: Sendable {
    /// Down-slope acceleration (m/s²) that counts as sliding.
    public var trigger: Double
    /// How long the trigger must hold, seconds.
    public var confirmation: Double
    private var history: [(time: Double, angle: Double)] = []
    private var candidateStart: Double?
    private var slideStart: (time: Double, angle: Double)?
    private var slideSamples: [(time: Double, a: Double)] = []

    public init(trigger: Double = 0.25, confirmation: Double = 0.05) {
        self.trigger = trigger
        self.confirmation = confirmation
    }

    public var isSliding: Bool { slideStart != nil }

    /// - Parameters:
    ///   - angle: incline in radians.
    ///   - acceleration: acceleration down the slope, m/s².
    public mutating func process(time: Double, angle: Double, acceleration: Double) -> SlideEvent? {
        if let start = slideStart {
            slideSamples.append((time, acceleration))
            let elapsed = time - start.time
            // The slide ends at the stop (deceleration), or when it goes quiet, or after 3 s.
            let quiet = slideSamples.suffix(10).allSatisfy { abs($0.a) < trigger * 0.5 } && slideSamples.count >= 10
            if acceleration < -trigger || quiet || elapsed > 3 {
                slideStart = nil
                return finish(start: start, end: time)
            }
            return nil
        }
        history.append((time, angle))
        history.removeAll { time - $0.time > 1.0 }
        if acceleration > trigger {
            if candidateStart == nil { candidateStart = time }
            if let c = candidateStart, time - c >= confirmation {
                // Angle 0.1–0.3 s before the slide began: the board was still.
                let before = history.filter { $0.time < c - 0.1 && $0.time > c - 0.3 }.map(\.angle)
                let angleAtStart = before.isEmpty ? (history.first?.angle ?? angle) : Statistics.mean(before)
                slideStart = (c, angleAtStart)
                slideSamples = []
                candidateStart = nil
            }
        } else {
            candidateStart = nil
        }
        return nil
    }

    private mutating func finish(start: (time: Double, angle: Double), end: Double) -> SlideEvent {
        // Skip the first 30 ms (static friction letting go) and samples after the stop.
        let usable = slideSamples.filter { $0.time > start.time + 0.03 && $0.a > -trigger }.map(\.a)
        let acceleration = usable.count >= 5 ? Statistics.mean(usable) : nil
        slideSamples = []
        return SlideEvent(angle: start.angle, acceleration: acceleration, duration: end - start.time)
    }

    public mutating func reset() {
        history = []
        candidateStart = nil
        slideStart = nil
        slideSamples = []
    }

    /// Splits a gravity vector (g, device frame, phone lying on the board) and a user
    /// acceleration (g) into the board's incline (radians) and the acceleration down the slope (m/s²).
    public static func inclineComponents(gravity g: SIMD3<Double>, userAcceleration a: SIMD3<Double>) -> (angle: Double, downSlope: Double) {
        let n = Inclinometer.length(g)
        guard n > 0 else { return (0, 0) }
        let angle = acos(min(1, abs(g.z) / n))
        let planar = SIMD2(g.x, g.y)
        let planarLength = (planar.x * planar.x + planar.y * planar.y).squareRoot()
        guard planarLength > 1e-6 else { return (angle, 0) }
        let down = planar / planarLength
        let along = (a.x * down.x + a.y * down.y) * Mechanics.standardGravity
        return (angle, along)
    }
}
