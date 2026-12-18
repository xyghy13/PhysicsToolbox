import CoreLocation
import SwiftUI
import ToolboxKit

enum SpeedUnit: String, CaseIterable, Identifiable {
    case kmh, ms, mph, knots
    var id: String { rawValue }
    var symbol: String {
        switch self {
        case .kmh: "km/h"
        case .ms: "m/s"
        case .mph: "mph"
        case .knots: "kn"
        }
    }
    func convert(_ metresPerSecond: Double) -> Double {
        switch self {
        case .kmh: metresPerSecond * 3.6
        case .ms: metresPerSecond
        case .mph: metresPerSecond * 2.236_936
        case .knots: metresPerSecond * 1.943_844
        }
    }
}

@MainActor
@Observable
final class GPSModel {
    var unit = SpeedUnit.kmh
    private(set) var latest: LocationReading?
    private(set) var distance = 0.0
    private(set) var maxSpeed = 0.0
    private(set) var points: [ChartPoint] = []
    @ObservationIgnored private var lastGood: CLLocation?
    @ObservationIgnored private var start: Date?
    let recorder = Recorder(name: "gps", columns: ["latitude", "longitude", "altitude (m)", "speed (m/s)", "course (°)", "accuracy (m)"])

    func run() async {
        await LocationService.shared.streamLocations { [weak self] r in self?.receive(r) }
    }

    private func receive(_ r: LocationReading) {
        latest = r
        let t0 = start ?? r.time
        start = t0
        let t = r.time.timeIntervalSince(t0)
        if r.speed >= 0 {
            maxSpeed = max(maxSpeed, r.speed)
            points.append(ChartPoint(x: t, y: r.speed))
        }
        // Add to the distance only with a good fix, and ignore jitter while standing still.
        if r.horizontalAccuracy >= 0, r.horizontalAccuracy < 20 {
            let here = r.location
            if let last = lastGood {
                let step = here.distance(from: last)
                if step > max(r.horizontalAccuracy * 0.5, 2) {
                    distance += step
                    lastGood = here
                }
            } else {
                lastGood = here
            }
        }
        recorder.append(time: r.time.timeIntervalSinceReferenceDate,
                        values: [r.latitude, r.longitude, r.altitude, r.speed, r.course, r.horizontalAccuracy])
    }

    var averageSpeed: Double? {
        guard let start, let latest, latest.time.timeIntervalSince(start) > 5 else { return nil }
        return distance / latest.time.timeIntervalSince(start)
    }

    func reset() {
        distance = 0
        maxSpeed = 0
        points = []
        lastGood = nil
        start = nil
    }
}

struct GPSTool: View {
    @State private var model = GPSModel()
    private var location = LocationService.shared

    var body: some View {
        ToolContainer(tool: .gps) {
            if location.isDenied {
                PermissionNotice(message: "Location access is off. Allow it in Settings to measure speed and position.")
            }
            if let r = model.latest {
                Card {
                    BigReadout(value: r.speed >= 0 ? model.unit.convert(r.speed).fixed(1) : "—", unit: model.unit.symbol, caption: "Speed")
                    StatGrid(columns: 3) {
                        StatReadout(title: "Course", value: r.course >= 0 ? r.course.fixed(0) + "°" : "—")
                        StatReadout(title: "Max", value: model.unit.convert(model.maxSpeed).fixed(1))
                        StatReadout(title: "Average", value: model.averageSpeed.map { model.unit.convert($0).fixed(1) } ?? "—")
                        StatReadout(title: "Distance", value: model.distance >= 1000 ? (model.distance / 1000).fixed(2) : model.distance.fixed(0),
                                    unit: model.distance >= 1000 ? "km" : "m")
                        StatReadout(title: "Altitude", value: r.altitude.fixed(0), unit: "m")
                        StatReadout(title: "Accuracy", value: "±" + r.horizontalAccuracy.fixed(0), unit: "m",
                                    tint: r.horizontalAccuracy > 20 ? .orange : .primary)
                    }
                }
                Card(title: "Position") {
                    Text(verbatim: "\(r.latitude.fixed(6)), \(r.longitude.fixed(6))")
                        .font(.body.monospacedDigit())
                        .textSelection(.enabled)
                }
                Card {
                    LiveChart(series: [ChartSeries(name: "v", color: .teal, points: model.points.map { ChartPoint(x: $0.x, y: model.unit.convert($0.y)) })],
                              yLabel: model.unit.symbol)
                }
            } else if !location.isDenied {
                Card { ProgressView("Waiting for a GPS fix…") }
            }
            Card {
                Picker("Unit", selection: $model.unit) {
                    ForEach(SpeedUnit.allCases) { Text(verbatim: $0.symbol).tag($0) }
                }
                .pickerStyle(.segmented)
                Button("Reset trip", systemImage: "arrow.counterclockwise") { model.reset() }
            }
            Card { RecordControls(recorder: model.recorder) }
        }
        .task { await model.run() }
    }
}
