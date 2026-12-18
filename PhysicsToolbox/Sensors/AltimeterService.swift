import CoreMotion
import Foundation
import ToolboxKit

struct AltitudeSample {
    var time: TimeInterval
    /// Metres since updates started.
    var relativeAltitude: Double
    /// hPa.
    var pressure: Double
    /// Metres above sea level (GPS + barometer), when available.
    var absoluteAltitude: Double?
    var absoluteAccuracy: Double?
}

/// Barometer access through CMAltimeter (about one reading per second).
@MainActor
final class AltimeterService {
    static let shared = AltimeterService()
    private let altimeter = CMAltimeter()
    private var absolute: (altitude: Double, accuracy: Double)?
    private var handler: ((AltitudeSample) -> Void)?

    /// Delivers readings for as long as the calling task runs.
    func stream(_ handler: @escaping (AltitudeSample) -> Void) async {
        if AppEnvironment.isSimulated {
            await simulate(handler)
            return
        }
        guard CMAltimeter.isRelativeAltitudeAvailable() else { return }
        let start = ProcessInfo.processInfo.systemUptime
        self.handler = handler
        if CMAltimeter.isAbsoluteAltitudeAvailable() {
            altimeter.startAbsoluteAltitudeUpdates(to: .main) { [weak self] data, _ in
                guard let data else { return }
                let reading = (data.altitude, data.accuracy)
                MainActor.assumeIsolated { self?.absolute = reading }
            }
        }
        altimeter.startRelativeAltitudeUpdates(to: .main) { [weak self] data, _ in
            guard let data else { return }
            let relative = data.relativeAltitude.doubleValue
            let pressure = data.pressure.doubleValue * 10 // kPa → hPa
            let time = data.timestamp - start
            MainActor.assumeIsolated {
                guard let self else { return }
                self.handler?(AltitudeSample(time: time, relativeAltitude: relative, pressure: pressure,
                                             absoluteAltitude: self.absolute?.altitude, absoluteAccuracy: self.absolute?.accuracy))
            }
        }
        await waitUntilCancelled()
        altimeter.stopRelativeAltitudeUpdates()
        altimeter.stopAbsoluteAltitudeUpdates()
        absolute = nil
        self.handler = nil
    }

    /// Demo: riding a lift up one floor (3 m) every 20 s, on a day with slowly falling pressure.
    private func simulate(_ handler: @escaping (AltitudeSample) -> Void) async {
        let start = ContinuousClock.now
        while !Task.isCancelled {
            let t = (ContinuousClock.now - start).seconds
            let floors = floor(t / 20)
            let ride = min(max((t.truncatingRemainder(dividingBy: 20) - 15) / 4, 0), 1)
            let height = 3 * (floors + ride) + 0.05 * sin(t)
            let seaLevel = 1012.4 - 0.4 * t / 3600 * 60 // falling fast so the trend shows
            let pressure = Barometric.pressure(altitude: 42 + height, seaLevelPressure: seaLevel)
            handler(AltitudeSample(time: t, relativeAltitude: height, pressure: pressure,
                                   absoluteAltitude: 42 + height, absoluteAccuracy: 4.5))
            try? await Task.sleep(for: .milliseconds(500))
        }
    }
}
