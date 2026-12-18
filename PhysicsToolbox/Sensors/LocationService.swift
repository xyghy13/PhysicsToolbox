import CoreLocation
import Foundation

struct LocationReading {
    var time: Date
    var latitude: Double
    var longitude: Double
    /// Metres above sea level.
    var altitude: Double
    var horizontalAccuracy: Double
    var verticalAccuracy: Double
    /// m/s, negative when unknown.
    var speed: Double
    var speedAccuracy: Double
    /// Degrees from true north, negative when unknown.
    var course: Double

    var location: CLLocation {
        CLLocation(coordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude), altitude: altitude,
                   horizontalAccuracy: horizontalAccuracy, verticalAccuracy: verticalAccuracy, timestamp: time)
    }
}

struct HeadingReading {
    var magnetic: Double
    /// Negative when true north is unknown (no location).
    var trueHeading: Double
    /// Degrees; negative means the compass needs calibration.
    var accuracy: Double
}

/// GPS position and compass heading.
@MainActor
@Observable
final class LocationService: NSObject, CLLocationManagerDelegate {
    static let shared = LocationService()

    private let manager = CLLocationManager()
    private(set) var authorization: CLAuthorizationStatus
    @ObservationIgnored private var locationHandlers: [UUID: (LocationReading) -> Void] = [:]
    @ObservationIgnored private var headingHandlers: [UUID: (HeadingReading) -> Void] = [:]

    override init() {
        authorization = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.activityType = .other
        manager.headingFilter = 0.5
    }

    var isDenied: Bool {
        !AppEnvironment.isSimulated && (authorization == .denied || authorization == .restricted)
    }

    func requestPermission() {
        if authorization == .notDetermined { manager.requestWhenInUseAuthorization() }
    }

    func streamLocations(_ handler: @escaping (LocationReading) -> Void) async {
        if AppEnvironment.isSimulated {
            await simulateLocations(handler)
            return
        }
        requestPermission()
        let id = UUID()
        locationHandlers[id] = handler
        manager.startUpdatingLocation()
        await waitUntilCancelled()
        locationHandlers[id] = nil
        if locationHandlers.isEmpty { manager.stopUpdatingLocation() }
    }

    /// Heading; also runs location updates (when allowed) so true north is known.
    func streamHeadings(_ handler: @escaping (HeadingReading) -> Void) async {
        if AppEnvironment.isSimulated {
            await simulateHeadings(handler)
            return
        }
        requestPermission()
        let id = UUID()
        headingHandlers[id] = handler
        manager.startUpdatingHeading()
        manager.startUpdatingLocation()
        await waitUntilCancelled()
        headingHandlers[id] = nil
        if headingHandlers.isEmpty { manager.stopUpdatingHeading() }
        if locationHandlers.isEmpty { manager.stopUpdatingLocation() }
    }

    // MARK: CLLocationManagerDelegate (called on the main thread, where the manager was made)

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        MainActor.assumeIsolated { self.authorization = status }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let readings = locations.map { l in
            LocationReading(time: l.timestamp, latitude: l.coordinate.latitude, longitude: l.coordinate.longitude,
                            altitude: l.altitude, horizontalAccuracy: l.horizontalAccuracy, verticalAccuracy: l.verticalAccuracy,
                            speed: l.speed, speedAccuracy: l.speedAccuracy, course: l.course)
        }
        MainActor.assumeIsolated {
            for r in readings { for h in self.locationHandlers.values { h(r) } }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateHeading newHeading: CLHeading) {
        let reading = HeadingReading(magnetic: newHeading.magneticHeading, trueHeading: newHeading.trueHeading,
                                     accuracy: newHeading.headingAccuracy)
        MainActor.assumeIsolated {
            for h in self.headingHandlers.values { h(reading) }
        }
    }

    nonisolated func locationManagerShouldDisplayHeadingCalibration(_ manager: CLLocationManager) -> Bool { true }

    // MARK: Demo

    /// Jogging round a 150 m circle near the Greenwich meridian.
    private func simulateLocations(_ handler: @escaping (LocationReading) -> Void) async {
        let start = ContinuousClock.now
        let centre = (lat: 51.4779, lon: -0.0015)
        let radius = 150.0
        while !Task.isCancelled {
            let t = (ContinuousClock.now - start).seconds
            let speed = 3.2 + 0.4 * sin(t / 7)
            let angle = speed * t / radius
            let north = radius * sin(angle), east = radius * cos(angle)
            let lat = centre.lat + north / 111_320
            let lon = centre.lon + east / (111_320 * cos(centre.lat * .pi / 180))
            var course = (90 - (angle * 180 / .pi + 90)).truncatingRemainder(dividingBy: 360)
            if course < 0 { course += 360 }
            handler(LocationReading(time: .now, latitude: lat, longitude: lon, altitude: 46 + 2 * sin(angle),
                                    horizontalAccuracy: 4.7, verticalAccuracy: 3.1, speed: speed, speedAccuracy: 0.4, course: course))
            try? await Task.sleep(for: .seconds(1))
        }
    }

    private func simulateHeadings(_ handler: @escaping (HeadingReading) -> Void) async {
        let start = ContinuousClock.now
        while !Task.isCancelled {
            let t = (ContinuousClock.now - start).seconds
            var magnetic = (35 + 40 * sin(t / 6)).truncatingRemainder(dividingBy: 360)
            if magnetic < 0 { magnetic += 360 }
            var trueHeading = magnetic - 0.4 // declination near London
            if trueHeading < 0 { trueHeading += 360 }
            handler(HeadingReading(magnetic: magnetic, trueHeading: trueHeading, accuracy: 5))
            try? await Task.sleep(for: .milliseconds(50))
        }
    }
}
