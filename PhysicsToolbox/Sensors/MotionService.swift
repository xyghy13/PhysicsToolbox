import CoreMotion
import Foundation

/// One Core Motion reading. Vectors are in the device frame (x right, y up the screen, z out
/// of the screen); accelerations in g, rotation in rad/s, magnetic field in µT.
struct MotionSample {
    var time: TimeInterval
    var gravity: SIMD3<Double>
    var userAcceleration: SIMD3<Double>
    var rotationRate: SIMD3<Double>
    /// Roll, pitch, yaw in radians.
    var attitude: SIMD3<Double>
    var magneticField: SIMD3<Double>
    /// -1 uncalibrated ... 2 high.
    var magneticAccuracy: Int
    /// Heading in degrees from magnetic north, if a magnetometer frame is in use.
    var heading: Double?

    /// What an accelerometer reads: gravity plus the phone's own acceleration.
    var totalAcceleration: SIMD3<Double> { gravity + userAcceleration }
}

/// What the simulated motion sensors should act out (only used in demo mode).
enum MotionScenario {
    case handheld, pendulum, spring, freeFall, slide, spin, vibration
}

/// Shared Core Motion access. Apple recommends one CMMotionManager per app; tools subscribe and
/// updates run at 100 Hz while anyone is subscribed.
@MainActor
final class MotionService {
    static let shared = MotionService()
    static let rate = 100.0

    private let manager = CMMotionManager()
    private var handlers: [UUID: (MotionSample) -> Void] = [:]
    private var simulation: Task<Void, Never>?
    var scenario: MotionScenario = .handheld

    var isAvailable: Bool { manager.isDeviceMotionAvailable }
    var isMagnetometerAvailable: Bool { manager.isMagnetometerAvailable }

    func subscribe(_ handler: @escaping (MotionSample) -> Void) -> UUID {
        let id = UUID()
        handlers[id] = handler
        if handlers.count == 1 { start() }
        return id
    }

    func unsubscribe(_ id: UUID) {
        handlers[id] = nil
        if handlers.isEmpty { stop() }
    }

    /// Subscribes for as long as the calling task runs (use from a view's `.task`).
    func stream(scenario: MotionScenario = .handheld, _ handler: @escaping (MotionSample) -> Void) async {
        self.scenario = scenario
        let id = subscribe(handler)
        await waitUntilCancelled()
        unsubscribe(id)
    }

    private func deliver(_ sample: MotionSample) {
        for handler in handlers.values { handler(sample) }
    }

    private func start() {
        if AppEnvironment.isSimulated {
            simulation = Task { [weak self] in
                let start = ContinuousClock.now
                var simulator = MotionSimulator()
                while !Task.isCancelled {
                    let t = (ContinuousClock.now - start).seconds
                    guard let self else { return }
                    // Catch up in 10 ms steps so the sample rate stays at 100 Hz.
                    while simulator.time + 0.01 <= t {
                        self.deliver(simulator.next(scenario: self.scenario))
                    }
                    try? await Task.sleep(for: .milliseconds(10))
                }
            }
            return
        }
        guard manager.isDeviceMotionAvailable else { return }
        manager.deviceMotionUpdateInterval = 1 / Self.rate
        let frames = CMMotionManager.availableAttitudeReferenceFrames()
        let frame: CMAttitudeReferenceFrame = frames.contains(.xMagneticNorthZVertical) ? .xMagneticNorthZVertical : .xArbitraryCorrectedZVertical
        if manager.isMagnetometerAvailable {
            manager.magnetometerUpdateInterval = 1 / Self.rate
            manager.startMagnetometerUpdates()
        }
        manager.startDeviceMotionUpdates(using: frame, to: .main) { [weak self] motion, _ in
            guard let self, let motion else { return }
            MainActor.assumeIsolated {
                self.deliver(self.sample(from: motion, magneticFrame: frame == .xMagneticNorthZVertical))
            }
        }
    }

    private func stop() {
        simulation?.cancel()
        simulation = nil
        manager.stopDeviceMotionUpdates()
        manager.stopMagnetometerUpdates()
    }

    private func sample(from m: CMDeviceMotion, magneticFrame: Bool) -> MotionSample {
        var field = SIMD3(m.magneticField.field.x, m.magneticField.field.y, m.magneticField.field.z)
        var accuracy = Int(m.magneticField.accuracy.rawValue)
        // Without a magnetometer reference frame the calibrated field is empty; fall back to raw.
        if !magneticFrame || m.magneticField.accuracy == .uncalibrated, let raw = manager.magnetometerData {
            field = SIMD3(raw.magneticField.x, raw.magneticField.y, raw.magneticField.z)
            accuracy = -1
        }
        return MotionSample(
            time: m.timestamp,
            gravity: SIMD3(m.gravity.x, m.gravity.y, m.gravity.z),
            userAcceleration: SIMD3(m.userAcceleration.x, m.userAcceleration.y, m.userAcceleration.z),
            rotationRate: SIMD3(m.rotationRate.x, m.rotationRate.y, m.rotationRate.z),
            attitude: SIMD3(m.attitude.roll, m.attitude.pitch, m.attitude.yaw),
            magneticField: field,
            magneticAccuracy: accuracy,
            heading: magneticFrame && m.heading >= 0 ? m.heading : nil
        )
    }
}

nonisolated extension Duration {
    var seconds: Double {
        let c = components
        return Double(c.seconds) + Double(c.attoseconds) * 1e-18
    }
}
